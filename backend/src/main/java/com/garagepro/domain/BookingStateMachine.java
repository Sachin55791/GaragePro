package com.garagepro.domain;

import com.garagepro.entity.BookingStatus;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * Pure, framework-free definition of the booking lifecycle:
 * REQUESTED -> ACCEPTED -> MECHANIC_ASSIGNED -> ON_THE_WAY -> ARRIVED -> IN_PROGRESS -> COMPLETED
 * plus REJECTED (from REQUESTED) and CANCELLED (before the mechanic leaves).
 */
public final class BookingStateMachine {
    private static final Map<BookingStatus, Set<BookingStatus>> ALLOWED = new EnumMap<>(BookingStatus.class);

    static {
        ALLOWED.put(BookingStatus.REQUESTED, EnumSet.of(BookingStatus.ACCEPTED, BookingStatus.REJECTED, BookingStatus.CANCELLED));
        ALLOWED.put(BookingStatus.ACCEPTED, EnumSet.of(BookingStatus.MECHANIC_ASSIGNED, BookingStatus.CANCELLED));
        ALLOWED.put(BookingStatus.MECHANIC_ASSIGNED, EnumSet.of(BookingStatus.ON_THE_WAY, BookingStatus.CANCELLED));
        ALLOWED.put(BookingStatus.ON_THE_WAY, EnumSet.of(BookingStatus.ARRIVED));
        ALLOWED.put(BookingStatus.ARRIVED, EnumSet.of(BookingStatus.IN_PROGRESS));
        ALLOWED.put(BookingStatus.IN_PROGRESS, EnumSet.of(BookingStatus.COMPLETED));
        ALLOWED.put(BookingStatus.COMPLETED, EnumSet.noneOf(BookingStatus.class));
        ALLOWED.put(BookingStatus.REJECTED, EnumSet.noneOf(BookingStatus.class));
        ALLOWED.put(BookingStatus.CANCELLED, EnumSet.noneOf(BookingStatus.class));
    }

    /** Statuses in which a mechanic is committed to the job (and therefore busy). */
    public static final Set<BookingStatus> MECHANIC_BUSY = EnumSet.of(
            BookingStatus.MECHANIC_ASSIGNED, BookingStatus.ON_THE_WAY, BookingStatus.ARRIVED, BookingStatus.IN_PROGRESS);

    /** Statuses a garage may set through the generic "progress" endpoint (decision/assignment have their own endpoints). */
    public static final Set<BookingStatus> PROGRESS_TARGETS = EnumSet.of(
            BookingStatus.ON_THE_WAY, BookingStatus.ARRIVED, BookingStatus.IN_PROGRESS, BookingStatus.COMPLETED);

    private BookingStateMachine() {}

    public static boolean canTransition(BookingStatus from, BookingStatus to) {
        if (from == null || to == null || from == to) return false;
        return ALLOWED.getOrDefault(from, Set.of()).contains(to);
    }

    public static boolean isTerminal(BookingStatus status) {
        return status == BookingStatus.COMPLETED || status == BookingStatus.REJECTED || status == BookingStatus.CANCELLED;
    }

    public static boolean isMechanicBusy(BookingStatus status) {
        return MECHANIC_BUSY.contains(status);
    }

    public static boolean customerMayCancel(BookingStatus status) {
        return status == BookingStatus.REQUESTED || status == BookingStatus.ACCEPTED || status == BookingStatus.MECHANIC_ASSIGNED;
    }

    public static boolean liveTrackingStatus(BookingStatus status) {
        return status == BookingStatus.ON_THE_WAY || status == BookingStatus.ARRIVED;
    }
}
