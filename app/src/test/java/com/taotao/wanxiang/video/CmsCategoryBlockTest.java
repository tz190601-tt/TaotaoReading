package com.taotao.wanxiang.video;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

public class CmsCategoryBlockTest {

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

    private static boolean hasName(List<CmsCategory> roots, String name) {
        for (CmsCategory r : roots) {
            if (name.equals(r.name)) {
                return true;
            }
            if (hasName(r.children, name)) {
                return true;
            }
        }
        return false;
    }

    private static VodItem item(String id, String typeId, String typeName) {
        VodItem v = new VodItem();
        v.id = id;
        v.typeId = typeId;
        v.typeName = typeName;
        return v;
    }

    public static void main(String[] args) {
        check("blocked 伦理片", CmsCategory.isBlockedName("伦理片"));
        check("blocked 福利", CmsCategory.isBlockedName("福利专区"));
        check("blocked 成人", CmsCategory.isBlockedName("成人视频"));
        check("blocked 情色", CmsCategory.isBlockedName("情色"));
        check("blocked 色情", CmsCategory.isBlockedName("色情片"));
        check("blocked 写真", CmsCategory.isBlockedName("美女写真"));
        check("blocked 主播", CmsCategory.isBlockedName("主播秀"));
        check("blocked 艳情", CmsCategory.isBlockedName("艳情"));
        check("blocked H漫 lower", CmsCategory.isBlockedName("h漫"));
        check("blocked 18禁 spaced", CmsCategory.isBlockedName("18 禁"));
        check("blocked 午夜", CmsCategory.isBlockedName("午夜场"));
        check("blocked 三级", CmsCategory.isBlockedName("三级片"));
        check("blocked 港台三级", CmsCategory.isBlockedName("港台三级"));
        check("blocked 擦边短剧", CmsCategory.isBlockedName("擦边短剧"));
        check("blocked 擦边剧", CmsCategory.isBlockedName("擦边剧"));
        check("blocked 里番动漫", CmsCategory.isBlockedName("里番动漫"));
        check("blocked 繁体倫理片", CmsCategory.isBlockedName("倫理片"));
        check("blocked 繁体艷情", CmsCategory.isBlockedName("艷情"));
        check("blocked 繁体寫真", CmsCategory.isBlockedName("寫真"));
        check("blocked 繁体三級", CmsCategory.isBlockedName("港台三級"));
        check("blocked 繁体擦邊", CmsCategory.isBlockedName("擦邊短劇"));
        check("blocked 繁体裏番", CmsCategory.isBlockedName("裏番動漫"));
        check("keep 理论片", !CmsCategory.isBlockedName("理论片"));
        check("keep 繁体理論片", !CmsCategory.isBlockedName("理論片"));
        check("keep 短剧", !CmsCategory.isBlockedName("短剧"));
        check("keep 三国", !CmsCategory.isBlockedName("三国演义"));
        check("keep 电影", !CmsCategory.isBlockedName("电影"));
        check("keep 电视剧", !CmsCategory.isBlockedName("电视剧"));
        check("keep 综艺", !CmsCategory.isBlockedName("综艺"));
        check("keep 动漫", !CmsCategory.isBlockedName("动漫"));
        check("keep 动作片", !CmsCategory.isBlockedName("动作片"));
        check("keep null", !CmsCategory.isBlockedName(null));
        check("keep empty", !CmsCategory.isBlockedName(""));

        List<CmsCategory> flat = new ArrayList<>(Arrays.asList(
                new CmsCategory("1", "0", "电影"),
                new CmsCategory("11", "1", "动作片"),
                new CmsCategory("12", "1", "伦理片"),
                new CmsCategory("2", "0", "电视剧"),
                new CmsCategory("21", "2", "国产剧"),
                new CmsCategory("3", "0", "福利专区"),
                new CmsCategory("31", "3", "主播"),
                new CmsCategory("4", "0", "综艺"),
                new CmsCategory("5", "0", "动漫")));
        List<CmsCategory> tree = CmsCategory.buildTree(flat);
        Set<String> blockedIds = CmsCategory.blockedIds(tree);
        check("blockedIds 伦理 leaf", blockedIds.contains("12"));
        check("blockedIds 福利 root", blockedIds.contains("3"));
        check("blockedIds 福利 child inherited", blockedIds.contains("31"));
        check("blockedIds keeps 电影", !blockedIds.contains("1"));
        check("blockedIds keeps 动作", !blockedIds.contains("11"));

        List<CmsCategory> kept = CmsCategory.filterBlocked(tree);
        check("kept roots count", kept.size() == 4);
        check("kept 电影", hasName(kept, "电影"));
        check("kept 动作片", hasName(kept, "动作片"));
        check("kept 电视剧", hasName(kept, "电视剧"));
        check("kept 综艺", hasName(kept, "综艺"));
        check("kept 动漫", hasName(kept, "动漫"));
        check("dropped 伦理片", !hasName(kept, "伦理片"));
        check("dropped 福利专区", !hasName(kept, "福利专区"));
        check("dropped 主播 child", !hasName(kept, "主播"));
        check("original tree untouched", hasName(tree, "伦理片") && hasName(tree, "福利专区"));

        List<CmsCategory> patchKept = CmsCategory.filterBlocked(CmsCategory.buildTree(
                new ArrayList<>(Arrays.asList(
                        new CmsCategory("1", "0", "电影"),
                        new CmsCategory("11", "1", "港台三级"),
                        new CmsCategory("12", "1", "理论片"),
                        new CmsCategory("2", "0", "动漫"),
                        new CmsCategory("21", "2", "里番动漫"),
                        new CmsCategory("22", "2", "国产动漫"),
                        new CmsCategory("3", "0", "短剧"),
                        new CmsCategory("31", "3", "擦边短剧"),
                        new CmsCategory("4", "0", "倫理片")))));
        check("patch kept 电影", hasName(patchKept, "电影"));
        check("patch kept 理论片", hasName(patchKept, "理论片"));
        check("patch kept 国产动漫", hasName(patchKept, "国产动漫"));
        check("patch kept 短剧 root", hasName(patchKept, "短剧"));
        check("patch dropped 港台三级", !hasName(patchKept, "港台三级"));
        check("patch dropped 里番动漫", !hasName(patchKept, "里番动漫"));
        check("patch dropped 擦边短剧", !hasName(patchKept, "擦边短剧"));
        check("patch dropped 繁体倫理片", !hasName(patchKept, "倫理片"));

        List<CmsCategory> allBlocked = CmsCategory.filterBlocked(CmsCategory.buildTree(
                new ArrayList<>(Arrays.asList(
                        new CmsCategory("1", "0", "伦理片"),
                        new CmsCategory("2", "0", "成人")))));
        check("all blocked yields empty not crash", allBlocked.isEmpty());
        check("null roots safe", CmsCategory.filterBlocked(null).isEmpty());
        check("null blockedIds safe", CmsCategory.blockedIds(null).isEmpty());

        List<VodItem> items = new ArrayList<>(Arrays.asList(
                item("a", "11", "动作片"),
                item("b", "12", "伦理片"),
                item("c", "99", "福利"),
                item("d", "21", "国产剧"),
                item("e", "31", "主播"),
                item("f", "", "")));
        List<VodItem> visible = CmsCategory.filterBlockedItems(items, blockedIds);
        check("items visible count", visible.size() == 3);
        check("items keep action", visible.get(0).id.equals("a"));
        check("items keep drama", visible.get(1).id.equals("d"));
        check("items keep untyped", visible.get(2).id.equals("f"));
        check("items null safe", CmsCategory.filterBlockedItems(null, blockedIds).isEmpty());
        check("item null safe", !CmsCategory.isBlockedItem(null, blockedIds));

        System.out.println("CmsCategoryBlockTest: " + passed + " passed, " + failed + " failed");
        if (failed > 0) {
            System.exit(1);
        }
    }
}
