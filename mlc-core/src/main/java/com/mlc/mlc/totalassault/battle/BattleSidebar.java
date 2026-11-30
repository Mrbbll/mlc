package com.mlc.mlc.totalassault.battle;

import com.mlc.mlc.totalassault.TaText;
import io.papermc.paper.scoreboard.numbers.NumberFormat;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.scoreboard.Criteria;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Score;
import org.bukkit.scoreboard.Scoreboard;

import java.util.Locale;

/** 为战斗中的玩家显示独立的侧边栏倒计时，离开战斗后自动恢复原计分板。 */
final class BattleSidebar {
    private static final String OBJECTIVE_NAME = "ta_timer";

    private final Player player;
    private final Scoreboard previousScoreboard;
    private final Scoreboard scoreboard;
    private final Objective objective;
    private final String bossName;
    private final String difficulty;
    private boolean removed;

    BattleSidebar(Player player, String bossName, String difficulty, boolean mock) {
        this.player = player;
        this.bossName = bossName;
        this.difficulty = difficulty.toUpperCase(Locale.ROOT);
        var manager = Bukkit.getScoreboardManager();
        this.previousScoreboard = player.getScoreboard();
        this.scoreboard = manager.getNewScoreboard();
        Component title = TaText.line(mock ? "<b><#7ce8ff>总力战 · 模拟战</b>" : "<b><#ffd166>总力战 · 正式挑战</b>");
        this.objective = scoreboard.registerNewObjective(OBJECTIVE_NAME, Criteria.DUMMY, title);
        this.objective.setDisplaySlot(DisplaySlot.SIDEBAR);
        this.objective.numberFormat(NumberFormat.blank());
        player.setScoreboard(scoreboard);
    }

    void update(long attemptRemainingMillis, long challengeRemainingMillis, long totalBattleMillis, boolean inIntro) {
        if (removed || !player.isOnline()) return;
        setLine("l6", 6, "<#aab8b0>Boss：<#ffffff>" + TaText.escape(bossName));
        setLine("l5", 5, "<#aab8b0>难度：<#ffd166>" + TaText.escape(difficulty));
        setLine("l4", 4, " ");
        if (inIntro) {
            setLine("l3", 3, "<#aab8b0>本次剩余：<#7ce8ff>入场演出中");
        } else {
            String color = attemptRemainingMillis <= 30_000L ? "<#ffb4a8><b>" : "<#ffd166>";
            setLine("l3", 3, "<#aab8b0>本次剩余：" + color + formatClock(attemptRemainingMillis));
        }
        String challengeColor = challengeRemainingMillis <= 300_000L ? "<#ffb4a8>" : "<#b8ffde>";
        setLine("l2", 2, "<#aab8b0>挑战剩余：" + challengeColor + formatClock(challengeRemainingMillis));
        setLine("l1", 1, "<#aab8b0>累计用时：<#ffffff>" + formatClock(totalBattleMillis));
    }

    void remove() {
        if (removed) return;
        removed = true;
        if (player.isOnline() && player.getScoreboard().equals(scoreboard)) {
            player.setScoreboard(previousScoreboard);
        }
        objective.unregister();
    }

    private void setLine(String entry, int scoreValue, String miniText) {
        Score score = objective.getScore(entry);
        score.setScore(scoreValue);
        score.numberFormat(NumberFormat.blank());
        score.customName(TaText.line(miniText));
    }

    private static String formatClock(long millis) {
        long clamped = Math.max(0L, millis);
        long totalSeconds = (clamped + 999L) / 1000L;
        long hours = totalSeconds / 3600L;
        long minutes = (totalSeconds % 3600L) / 60L;
        long seconds = totalSeconds % 60L;
        if (hours > 0L) {
            return String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, seconds);
        }
        return String.format(Locale.ROOT, "%02d:%02d", minutes, seconds);
    }
}
