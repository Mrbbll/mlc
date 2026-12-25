package com.mlc.mlc.mlcmain.mlcworld;

import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;
import org.jetbrains.annotations.NotNull;

/**
 * 当 mlcworld 的季节发生变化（每 30 天默认轮换）时触发。
 */
public final class MlcSeasonChangeEvent extends Event {
    private static final HandlerList HANDLERS = new HandlerList();

    private final MlcCalendar.CalendarSnapshot previous;
    private final MlcCalendar.CalendarSnapshot current;

    public MlcSeasonChangeEvent(MlcCalendar.CalendarSnapshot previous, MlcCalendar.CalendarSnapshot current) {
        this.previous = previous;
        this.current = current;
    }

    public MlcCalendar.CalendarSnapshot previous() {
        return previous;
    }

    public MlcCalendar.CalendarSnapshot current() {
        return current;
    }

    @Override
    public @NotNull HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
