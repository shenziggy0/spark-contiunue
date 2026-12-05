package cn.local.spark;

import android.graphics.Rect;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/** 荣耀 V40 上抖音 41.4.0 的可访问性节点。页面或身份无法确认时不执行点击。 */
final class DouyinUi {
    private static final String APP = "com.ss.android.ugc.aweme";
    private static final String ID = APP + ":id/";

    private DouyinUi() {}

    private static String string(CharSequence value) {
        return value == null ? "" : value.toString();
    }

    private static Rect bounds(AccessibilityNodeInfo node) {
        Rect result = new Rect();
        node.getBoundsInScreen(result);
        return result;
    }

    private static boolean visible(AccessibilityNodeInfo node) {
        return node != null && node.isVisibleToUser() && !bounds(node).isEmpty();
    }

    private static boolean named(AccessibilityNodeInfo node, String label) {
        return label.equals(string(node.getText())) || label.equals(string(node.getContentDescription()));
    }

    private static AccessibilityNodeInfo uniqueId(AccessibilityNodeInfo parent, String id) {
        if (parent == null || !APP.equals(string(parent.getPackageName()))) return null;
        AccessibilityNodeInfo result = null;
        for (AccessibilityNodeInfo node : parent.findAccessibilityNodeInfosByViewId(ID + id)) {
            if (!visible(node)) continue;
            if (result != null) return null;
            result = node;
        }
        return result;
    }

    private static List<AccessibilityNodeInfo> children(AccessibilityNodeInfo parent) {
        List<AccessibilityNodeInfo> found = new ArrayList<>();
        for (int i = 0; i < parent.getChildCount(); i++) {
            AccessibilityNodeInfo child = parent.getChild(i);
            if (visible(child)) found.add(child);
        }
        return found;
    }

    private static List<AccessibilityNodeInfo> descendants(AccessibilityNodeInfo parent) {
        List<AccessibilityNodeInfo> result = new ArrayList<>();
        ArrayDeque<AccessibilityNodeInfo> queue = new ArrayDeque<>();
        queue.add(parent);
        while (!queue.isEmpty()) {
            AccessibilityNodeInfo node = queue.removeFirst();
            result.add(node);
            queue.addAll(children(node));
        }
        return result;
    }

    // 抖音私聊页和搜索页可能叠在消息列表上。空的全屏布局并不遮挡操作。
    private static boolean actionable(AccessibilityNodeInfo root) {
        for (AccessibilityNodeInfo node : descendants(root)) {
            if (node.isClickable() || node.isEditable()) return true;
        }
        return false;
    }

    private static boolean exposed(AccessibilityNodeInfo panel, AccessibilityNodeInfo root) {
        if (panel == null) return false;
        Rect window = bounds(root);
        for (AccessibilityNodeInfo node = panel; !node.equals(root); ) {
            AccessibilityNodeInfo parent = node.getParent();
            if (parent == null) return false;
            boolean later = false;
            for (AccessibilityNodeInfo sibling : children(parent)) {
                if (sibling.equals(node)) {
                    later = true;
                    continue;
                }
                if (!later) continue;
                Rect overlay = bounds(sibling);
                if (overlay.contains(window.centerX(), window.centerY()) &&
                        overlay.width() > window.width() * .45 && actionable(sibling)) return false;
            }
            node = parent;
        }
        return true;
    }

    static boolean click(AccessibilityNodeInfo node) {
        for (int level = 0; visible(node) && level < 8; level++, node = node.getParent()) {
            if (node.isEnabled() && node.isClickable()) return node.performAction(AccessibilityNodeInfo.ACTION_CLICK);
        }
        return false;
    }

    private static AccessibilityNodeInfo messageTab(AccessibilityNodeInfo root) {
        AccessibilityNodeInfo bar = uniqueId(root, "root_view");
        if (!exposed(bar, root)) return null;
        boolean home = false;
        boolean me = false;
        AccessibilityNodeInfo message = null;
        for (AccessibilityNodeInfo item : children(bar)) {
            AccessibilityNodeInfo label = uniqueId(item, "0o-");
            if (label == null) continue;
            home |= named(label, "首页");
            me |= named(label, "我");
            if (named(label, "消息") && item.isClickable()) message = item;
        }
        return home && me ? message : null;
    }

    static boolean home(AccessibilityNodeInfo root) {
        return messageTab(root) != null;
    }

    static boolean openInbox(AccessibilityNodeInfo root) {
        return click(messageTab(root));
    }

    private static AccessibilityNodeInfo conversationList(AccessibilityNodeInfo root) {
        AccessibilityNodeInfo panel = uniqueId(root, "message_fragment3_container");
        if (panel != null) return exposed(panel, root) ? uniqueId(panel, "zf7") : null;

        // 另一种消息首页没有 fragment 容器。标题和会话列表必须同属一个面板；
        // 顶部好友横栏也是 RecyclerView，不能把它当作纵向会话列表。
        panel = uniqueId(root, "pu4");
        AccessibilityNodeInfo title = uniqueId(uniqueId(panel, "16-"), "tv_title");
        if (title == null || !named(title, "消息")) return null;
        AccessibilityNodeInfo list = uniqueId(uniqueId(panel, "zf9"), "zf7");
        return list != null && string(list.getClassName()).endsWith("RecyclerView")
                && exposed(list, root) ? list : null;
    }

    static boolean inbox(AccessibilityNodeInfo root) {
        return conversationList(root) != null;
    }

    static boolean scrollUp(AccessibilityNodeInfo root) {
        AccessibilityNodeInfo list = conversationList(root);
        return list != null && list.performAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD);
    }

    static boolean scrollInbox(AccessibilityNodeInfo root) {
        AccessibilityNodeInfo list = conversationList(root);
        return list != null && list.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD);
    }

    // 每个会话行都有一个头像、一行姓名和一行最近消息。只匹配同一行的头像及其右侧的姓名。
    private static boolean nameMatches(AccessibilityNodeInfo node, String target) {
        return target.equals(string(node.getText()).trim()) || target.equals(string(node.getContentDescription()).trim());
    }

    private static boolean matchesContact(AccessibilityNodeInfo row, String target) {
        for (AccessibilityNodeInfo avatar : children(row)) {
            if (!string(avatar.getClassName()).endsWith("ImageView") || !nameMatches(avatar, target)) continue;
            Rect image = bounds(avatar);
            if (image.centerX() >= bounds(row).centerX()) continue;
            for (AccessibilityNodeInfo label : children(row)) {
                if (!string(label.getClassName()).endsWith("TextView") || !nameMatches(label, target)) continue;
                Rect name = bounds(label);
                if (name.left >= image.right && name.centerY() >= image.top && name.centerY() <= image.centerY()) {
                    return true;
                }
            }
        }
        return false;
    }

    static int openContact(AccessibilityNodeInfo root, String target) {
        return openContact(root, target, false);
    }

    static int openContact(AccessibilityNodeInfo root, String target, boolean group) {
        // 列表中群聊和私聊的头像、标题结构一致。这里只打开候选项，进入后由 chat 核对类型。
        if (target == null || target.isEmpty()) return -1;
        AccessibilityNodeInfo list = conversationList(root);
        if (list == null) return -1;
        AccessibilityNodeInfo match = null;
        for (AccessibilityNodeInfo row : children(list)) {
            if (!matchesContact(row, target)) continue;
            if (match != null) return -1;
            match = row;
        }
        if (match == null) return 0;
        if (match.isClickable()) return click(match) ? 1 : -1;
        Rect rowBox = bounds(match);
        for (AccessibilityNodeInfo child : children(match)) {
            if (child.isClickable() && bounds(child).equals(rowBox)) return click(child) ? 1 : -1;
        }
        return -1;
    }

    private static AccessibilityNodeInfo chatPanel(AccessibilityNodeInfo root) {
        AccessibilityNodeInfo panel = uniqueId(root, "d6n");
        return exposed(panel, root) ? panel : null;
    }

    static AccessibilityNodeInfo editor(AccessibilityNodeInfo root) {
        return panelEditor(chatPanel(root));
    }

    private static AccessibilityNodeInfo panelEditor(AccessibilityNodeInfo panel) {
        AccessibilityNodeInfo node = uniqueId(panel, "msg_et");
        return node != null && node.isEditable() && node.isEnabled() ? node : null;
    }

    static boolean chat(AccessibilityNodeInfo root, String target) {
        return chat(root, target, false);
    }

    static boolean chat(AccessibilityNodeInfo root, String target, boolean group) {
        if (target == null || target.isEmpty()) return false;
        AccessibilityNodeInfo panel = chatPanel(root);
        if (panelEditor(panel) == null || uniqueId(panel, "v54") == null) return false;
        AccessibilityNodeInfo bar = uniqueId(panel, "qei");
        AccessibilityNodeInfo profile = uniqueId(bar, "2bd");
        AccessibilityNodeInfo title = uniqueId(profile, "vv_");
        if (title == null || !target.equals(string(title.getText()).trim()) || uniqueId(profile, "bw7") == null) return false;

        // 两种会话共用标题和通话控件。群成员数在标题旁，群和个人的更多按钮也不同。
        AccessibilityNodeInfo count = uniqueId(profile, "pw7");
        AccessibilityNodeInfo more = uniqueId(bar, "xwe");
        boolean groupMore = uniqueId(more, "osq") != null;
        if (group) {
            if (count == null || !groupMore || uniqueId(more, "lus") != null) return false;
            AccessibilityNodeInfo titleParent = title.getParent();
            return titleParent != null && titleParent.equals(count.getParent())
                    && string(count.getText()).trim().matches("\\([1-9][0-9]*\\)");
        }
        // 私聊可能没有在线状态副标题；身份由精确标题、个人菜单和会话结构核对。
        return count == null && !groupMore && uniqueId(more, "lus") != null && uniqueId(bar, "di+") != null;
    }

    static AccessibilityNodeInfo sendButton(AccessibilityNodeInfo root) {
        AccessibilityNodeInfo composer = uniqueId(chatPanel(root), "mt0");
        if (composer == null) return null;
        AccessibilityNodeInfo found = null;
        for (AccessibilityNodeInfo node : descendants(composer)) {
            if (!node.isClickable() || !node.isEnabled() || !named(node, "发送")) continue;
            if (found != null) return null;
            found = node;
        }
        return found;
    }

    // 聊天气泡有同一行的头像。只接受位于右侧头像左边的消息，排除日期和输入框。
    static boolean hasOutgoing(AccessibilityNodeInfo root, String text) {
        AccessibilityNodeInfo history = uniqueId(chatPanel(root), "v54");
        if (history == null || text == null || text.isEmpty()) return false;
        Rect list = bounds(history);
        for (AccessibilityNodeInfo row : children(history)) {
            Rect avatar = null;
            for (AccessibilityNodeInfo node : children(row)) {
                Rect box = bounds(node);
                if (box.left > list.left + list.width() * .85 && string(node.getClassName()).endsWith("Button")
                        && string(node.getContentDescription()).endsWith("的头像")) {
                    avatar = box;
                    break;
                }
            }
            if (avatar == null) continue;
            for (AccessibilityNodeInfo node : children(row)) {
                Rect box = bounds(node);
                if (named(node, text) && box.right <= avatar.left && box.right > list.centerX()
                        && box.bottom >= avatar.top && box.top <= avatar.bottom) return true;
            }
        }
        return false;
    }
}
