package com.mlc.mlc.mlcmain.mlcworld;

import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;
import org.jetbrains.annotations.NotNull;

/**
 * 当 mlcworld 的现实同步日期跨越午夜进入新的一天时触发。
 */
public final class MlcDateChangeEvent extends Event {
    private static final HandlerList HANDLERS = new HandlerList();

    private final MlcCalendar.CalendarSnapshot previous;
    private final MlcCalendar.CalendarSnapshot current;

    public MlcDateChangeEvent(MlcCalendar.CalendarSnapshot previous, MlcCalendar.CalendarSnapshot current) {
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
