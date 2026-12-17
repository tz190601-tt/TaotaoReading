package com.taotao.wanxiang.video;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class BuiltinRemovalLogicTest {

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

    private static VideoSite site(long configId, String key, String api, boolean enabled) {
        VideoSite s = new VideoSite();
        s.configId = configId;
        s.key = key;
        s.api = api;
        s.enabled = enabled;
        s.type = 1;
        return s;
    }

    public static void main(String[] args) {
        check("builtin source matched", BuiltinRemovalLogic.isBuiltinSource("builtin"));
        check("file source not builtin", !BuiltinRemovalLogic.isBuiltinSource("file"));
        check("url source not builtin", !BuiltinRemovalLogic.isBuiltinSource("url"));
        check("paste source not builtin", !BuiltinRemovalLogic.isBuiltinSource("paste"));
        check("null source not builtin", !BuiltinRemovalLogic.isBuiltinSource(null));
        check("empty source not builtin", !BuiltinRemovalLogic.isBuiltinSource(""));

        List<VideoSite> builtin = new ArrayList<>();
        builtin.add(site(1, "jinying", "https://a.example.com/api", true));
        builtin.add(site(1, "modu", "https://b.example.com/api", true));
        builtin.add(site(1, "orphan", "https://c.example.com/api", false));

        List<VideoSite> user = new ArrayList<>();
        user.add(site(7, "jinying", "https://a.example.com/api", true));
        user.add(site(7, "modu", "https://other.example.com/api", true));
        user.add(site(9, "jinying", "https://a.example.com/api", true));

        Map<String, String> remap = BuiltinRemovalLogic.remapTargets(builtin, user);
        check("exact key+api remapped", "7:jinying".equals(remap.get("1:jinying")));
        check("first user match wins", remap.size() == 1);
        check("api mismatch not remapped", !remap.containsKey("1:modu"));
        check("orphan not remapped", !remap.containsKey("1:orphan"));
        check("empty builtin no remap",
                BuiltinRemovalLogic.remapTargets(new ArrayList<>(), user).isEmpty());
        check("null inputs safe", BuiltinRemovalLogic.remapTargets(null, null).isEmpty());

        check("same site trims api", BuiltinRemovalLogic.sameSite(
                site(1, "k", " https://a.example.com/api ", true),
                site(2, "k", "https://a.example.com/api", true)));
        check("same site key differs", !BuiltinRemovalLogic.sameSite(
                site(1, "k1", "https://a.example.com/api", true),
                site(2, "k2", "https://a.example.com/api", true)));

        String sig = BuiltinRemovalLogic.siteSignature(user);
        check("signature stable", sig.equals(BuiltinRemovalLogic.siteSignature(user)));
        check("no reload when unchanged",
                !BuiltinRemovalLogic.shouldReloadSites(sig, user, false));
        check("reload when current missing",
                BuiltinRemovalLogic.shouldReloadSites(sig, user, true));
        List<VideoSite> changed = new ArrayList<>(user);
        changed.add(site(9, "new", "https://n.example.com/api", true));
        check("reload when site added",
                BuiltinRemovalLogic.shouldReloadSites(sig, changed, false));
        check("reload when all removed",
                BuiltinRemovalLogic.shouldReloadSites(sig, new ArrayList<>(), false));
        check("empty signature", BuiltinRemovalLogic.siteSignature(null).isEmpty());
        check("null loaded signature reloads on sites",
                BuiltinRemovalLogic.shouldReloadSites(null, user, false));

        System.out.println("BuiltinRemovalLogicTest: " + passed + " passed, "
                + failed + " failed");
        if (failed > 0) {
            System.exit(1);
        }
    }
}
