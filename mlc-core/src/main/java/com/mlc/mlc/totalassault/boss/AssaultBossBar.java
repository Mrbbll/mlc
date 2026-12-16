package com.mlc.mlc.totalassault.boss;

import com.mlc.mlc.totalassault.TaText;
import net.kyori.adventure.bossbar.BossBar;
import org.bukkit.entity.Player;

/**
 * 总力战 Boss 的三条进度共用一个原版 BossBar 的标题。
 *
 * 标题由资源包中的图片字符组成，每条进度固定为二十格；三行图片使用各自的
 * 高度和基线位置，再用负宽度字符消除字符间隔并回到行首。
 * 原版进度固定为零，背景是否透明由客户端资源包决定。
 */
public final class AssaultBossBar {
    private static final int SEGMENTS = 20;
    // 与 mlc:totalassault_bossbar 的位图宽度及 U+E006 回退量对应。
    private static final int BAR_WIDTH = 2 * 24 + SEGMENTS * 12;
    private static final char HEALTH_EMPTY = '\uE000';
    private static final char HEALTH_FULL = '\uE001';
    private static final char STUN_EMPTY = '\uE002';
    private static final char STUN_FULL = '\uE003';
    private static final char ULTIMATE_EMPTY = '\uE004';
    private static final char ULTIMATE_FULL = '\uE005';
    /** 每行两端各有一个固定端帽，中间二十格独立表示进度。 */
    private static final char REWIND = '\uE006';
    private static final char HEALTH_LEFT = '\uE007';
    private static final char HEALTH_RIGHT = '\uE008';
    private static final char STUN_LEFT = '\uE009';
    private static final char STUN_RIGHT = '\uE00A';
    private static final char ULTIMATE_LEFT = '\uE00B';
    private static final char ULTIMATE_RIGHT = '\uE00C';
    /** 抵消图片字符默认的一像素间隔，使相邻图片紧密连接。 */
    private static final char CLOSE_GAP = '\uE00D';
    /** 资源包中依次定义一、二、四直到二百五十六像素的正向空白。 */
    private static final char SPACE_START = '\uE010';

    private final Player player;
    private final BossBar bar;
    private final String bossName;
    private int lastHealth = -1;
    private int lastStun = -1;
    private int lastUltimate = -1;

    public AssaultBossBar(Player player, String bossName, double health, double maximumHealth, double stun, double ultimate) {
        this.player = player;
        this.bossName = bossName;
        this.bar = BossBar.bossBar(TaText.line(""), 0, BossBar.Color.BLUE, BossBar.Overlay.PROGRESS);
        update(health, maximumHealth, stun, ultimate);
        player.showBossBar(bar);
    }

    /** 仅在显示格数改变时更新，避免每刻重复发送相同的标题。 */
    public void update(double health, double maximumHealth, double stun, double ultimate) {
        int healthSegments = segments(maximumHealth > 0 ? health / maximumHealth : 0);
        int stunSegments = segments(stun / 100.0);
        int ultimateSegments = segments(ultimate / 100.0);
        if (healthSegments == lastHealth && stunSegments == lastStun && ultimateSegments == lastUltimate) return;
        lastHealth = healthSegments;
        lastStun = stunSegments;
        lastUltimate = ultimateSegments;

        StringBuilder title = new StringBuilder("<font:mlc:totalassault_bossbar><!shadow><white>");
        appendRow(title, healthSegments, HEALTH_LEFT, HEALTH_RIGHT, HEALTH_FULL, HEALTH_EMPTY);
        title.append(REWIND);
        appendRow(title, stunSegments, STUN_LEFT, STUN_RIGHT, STUN_FULL, STUN_EMPTY);
        title.append(REWIND);
        appendRow(title, ultimateSegments, ULTIMATE_LEFT, ULTIMATE_RIGHT, ULTIMATE_FULL, ULTIMATE_EMPTY);
        // 回到条形左侧，在条形上方居中绘制名称，最后补足宽度以保持整体居中。
        title.append(REWIND);
        int nameWidth = nameWidth(bossName);
        int left = Math.max(0, (BAR_WIDTH - nameWidth) / 2);
        appendSpace(title, left);
        title.append("</white></font><#ffd166>").append(TaText.escape(bossName)).append("</#ffd166>");
        title.append("<font:mlc:totalassault_bossbar>");
        appendSpace(title, Math.max(0, BAR_WIDTH - left - nameWidth));
        title.append("</font>");
        bar.name(TaText.line(title.toString()));
    }

    public void remove() {
        player.hideBossBar(bar);
    }

    private static int segments(double progress) {
        return (int) Math.floor(Math.max(0, Math.min(1, progress)) * SEGMENTS);
    }

    private static void appendRow(StringBuilder title, int filled, char left, char right, char full, char empty) {
        appendImage(title, left);
        for (int i = 0; i < SEGMENTS; i++) appendImage(title, i < filled ? full : empty);
        appendImage(title, right);
    }

    private static void appendImage(StringBuilder title, char image) {
        title.append(image).append(CLOSE_GAP);
    }

    /** 按原版默认字体估算名称宽度；自定义字体可能需要调整。 */
    private static int nameWidth(String name) {
        return name.codePoints().map(character -> {
            if (character == ' ') return 4;
            if ("!.,:;|'i".indexOf(character) >= 0) return 2;
            if ("ltI[](){}".indexOf(character) >= 0) return 4;
            if (character >= 0x20 && character <= 0x7e) return 6;
            return 9;
        }).sum();
    }

    private static void appendSpace(StringBuilder title, int pixels) {
        for (int bit = 0; bit <= 8; bit++) {
            if ((pixels & (1 << bit)) != 0) title.append((char) (SPACE_START + bit));
        }
    }
}
