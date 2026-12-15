package io.github.defiro.engine.internal;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.Month;
import java.time.MonthDay;
import java.time.temporal.TemporalAdjusters;
import java.util.Set;

/**
 * Counts a legal deadline in working days (UC06), as the CPA does (art. 87.º): the day the request
 * arrives, weekends and holidays do not count, so a due date is always a working day.
 */
class WorkingDays {

    /** The mandatory national holidays (Código do Trabalho, art. 234.º) on the same date every year */
    private static final Set<MonthDay> FIXED_HOLIDAYS = Set.of(
            MonthDay.of(Month.JANUARY, 1),
            MonthDay.of(Month.APRIL, 25),
            MonthDay.of(Month.MAY, 1),
            MonthDay.of(Month.JUNE, 10),
            MonthDay.of(Month.AUGUST, 15),
            MonthDay.of(Month.OCTOBER, 5),
            MonthDay.of(Month.NOVEMBER, 1),
            MonthDay.of(Month.DECEMBER, 1),
            MonthDay.of(Month.DECEMBER, 8),
            MonthDay.of(Month.DECEMBER, 25));

    private static final int GOOD_FRIDAY_BEFORE_EASTER = 2;
    private static final int CORPUS_CHRISTI_AFTER_EASTER = 60;

    private final Set<LocalDate> organizationHolidays;

    /** @param organizationHolidays the dates the organization adds, such as the municipal holiday */
    WorkingDays(Set<LocalDate> organizationHolidays) {
        this.organizationHolidays = Set.copyOf(organizationHolidays);
    }

    /** The last day to act on a request that reached the step on this day. */
    LocalDate dueOn(LocalDate arrivedOn, int deadline) {
        LocalDate day = arrivedOn;
        for (int counted = 0; counted < deadline; counted++) {
            day = nextWorkingDay(day);
        }
        return day;
    }

    private LocalDate nextWorkingDay(LocalDate day) {
        LocalDate next = day.plusDays(1);
        while (!isWorkingDay(next)) {
            next = next.plusDays(1);
        }
        return next;
    }

    private boolean isWorkingDay(LocalDate day) {
        return !isWeekend(day) && !isNationalHoliday(day) && !organizationHolidays.contains(day);
    }

    private static boolean isWeekend(LocalDate day) {
        return day.getDayOfWeek() == DayOfWeek.SATURDAY || day.getDayOfWeek() == DayOfWeek.SUNDAY;
    }

    /** Easter Sunday is a holiday too, but as a Sunday it never counts. */
    private static boolean isNationalHoliday(LocalDate day) {
        LocalDate easter = easterSunday(day.getYear());
        return FIXED_HOLIDAYS.contains(MonthDay.from(day))
                || day.equals(easter.minusDays(GOOD_FRIDAY_BEFORE_EASTER))
                || day.equals(easter.plusDays(CORPUS_CHRISTI_AFTER_EASTER));
    }

    /**
     * The Sunday after the first full moon of spring, which the Church reads from a table and not
     * from the sky. This is Gauss's calculation of that table, with its two exceptions.
     */
    private static LocalDate easterSunday(int year) {
        int century = year / 100;
        int yearOfMoonCycle = year % 19;
        int centuryShift = 15 + century - century / 4 - (8 * century + 13) / 25;
        int fullMoon = (19 * yearOfMoonCycle + centuryShift) % 30;
        if (fullMoon == 29 || (fullMoon == 28 && yearOfMoonCycle > 10)) {
            fullMoon--;
        }
        return LocalDate.of(year, Month.MARCH, 21).plusDays(fullMoon).with(TemporalAdjusters.next(DayOfWeek.SUNDAY));
    }
}
