package com.taotao.wanxiang.video;

import com.taotao.wanxiang.util.SsrfGuard;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;

public class VideoSecurityTest {

    private static int passed = 0;
    private static int failed = 0;

    private static void check(String name, boolean ok) {
        if (ok) {
            passed++;
        } else {
            failed++;
            System.out.println("FAIL " + name);
        }
    }

    private static boolean ssrfBlocked(String url) {
        try {
            SsrfGuard.checkUrl(url);
            return false;
        } catch (IOException e) {
            return true;
        }
    }

    public static void main(String[] args) throws Exception {
        check("video segment private blocked",
                ssrfBlocked("https://192.168.1.1/seg.ts"));
        check("video segment loopback blocked",
                ssrfBlocked("https://127.0.0.1/seg.ts"));
        check("video segment metadata blocked",
                ssrfBlocked("https://169.254.169.254/seg.ts"));
        check("video segment public allowed",
                !ssrfBlocked("https://8.8.8.8/seg.ts"));

        VideoSite httpsSite = new VideoSite();
        httpsSite.api = "https://api.example.com/vod";
        httpsSite.httpsState = VideoSite.HTTPS_UNKNOWN;
        CmsClient client = new CmsClient(null);
        check("https site resolves direct",
                "https://api.example.com/vod".equals(client.resolveApi(httpsSite)));
        check("https site state ok", httpsSite.httpsState == VideoSite.HTTPS_OK);

        VideoSite droppedSite = new VideoSite();
        droppedSite.api = "http://api.example.com/vod";
        droppedSite.httpsState = VideoSite.HTTPS_DROPPED;
        boolean dropped = false;
        try {
            client.resolveApi(droppedSite);
        } catch (VideoException e) {
            dropped = e.kind == VideoException.Kind.HTTPS_DROPPED;
        }
        check("dropped site throws", dropped);

        VideoSite ftpSite = new VideoSite();
        ftpSite.api = "ftp://api.example.com/vod";
        boolean ftpDropped = false;
        try {
            client.resolveApi(ftpSite);
        } catch (VideoException e) {
            ftpDropped = e.kind == VideoException.Kind.HTTPS_DROPPED
                    && ftpSite.httpsState == VideoSite.HTTPS_DROPPED;
        }
        check("ftp site dropped", ftpDropped);

        List<ParseService> parses = Arrays.asList(
                service("http解析", "http://parse.example.com/?url="),
                service("https解析", "https://parse.example.com/?url="));
        String media = ParseFallback.extractMediaUrl(
                "{\"code\":200,\"url\":\"https://cdn.example.com/v/index.m3u8\"}");
        check("parse extract json url", "https://cdn.example.com/v/index.m3u8".equals(media));
        String mediaHttp = ParseFallback.extractMediaUrl(
                "{\"url\":\"http://cdn.example.com/v/index.m3u8\"}");
        check("parse extract rejects http media", mediaHttp == null);
        String mediaText = ParseFallback.extractMediaUrl(
                "play: https://cdn.example.com/a/b.mp4?x=1 end");
        check("parse extract text scan", mediaText != null
                && mediaText.startsWith("https://cdn.example.com/a/b.mp4"));

        check("parse http service filtered", ParseFallback.resolveViaParseServices(
                "https://page.example.com/1.html",
                Arrays.asList(service("http解析", "http://parse.example.com/?url="))) == null);
        check("parses list sanity", parses.size() == 2);

        System.out.println("VideoSecurityTest: " + passed + " passed, " + failed + " failed");
        if (failed > 0) {
            System.exit(1);
        }
    }

    private static ParseService service(String name, String url) {
        ParseService p = new ParseService();
        p.name = name;
        p.url = url;
        p.type = 0;
        return p;
    }
}
