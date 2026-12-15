package io.github.defiro.engine.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * UC06: the due date of a step, counted in working days (CPA, art. 87.º). Every expected date was
 * read from a calendar. Easter Sunday has no test of its own: it is a Sunday, which never counts.
 */
class WorkingDaysTest {

    static final WorkingDays NATIONAL = new WorkingDays(Set.of());

    @Test
    void theDayTheRequestArrivesDoesNotCount() {
        // Monday to Tuesday
        assertThat(NATIONAL.dueOn(day("2026-06-15"), 1)).isEqualTo(day("2026-06-16"));
    }

    @Test
    void saturdaysAndSundaysDoNotCount() {
        // Monday to the next Monday
        assertThat(NATIONAL.dueOn(day("2026-06-15"), 5)).isEqualTo(day("2026-06-22"));
    }

    @Test
    void aDeadlineThatWouldEndOnASaturdayEndsOnMonday() {
        // Friday to Monday
        assertThat(NATIONAL.dueOn(day("2026-06-12"), 1)).isEqualTo(day("2026-06-15"));
    }

    @ParameterizedTest(name = "{0}: arrived on {1}, due on {2}")
    @CsvSource({
        "1 January,   2025-12-31, 2026-01-02",
        "25 April,    2025-04-24, 2025-04-28",
        "1 May,       2026-04-30, 2026-05-04",
        "10 June,     2026-06-09, 2026-06-11",
        "15 August,   2025-08-14, 2025-08-18",
        "5 October,   2026-10-02, 2026-10-06",
        "1 November,  2027-10-29, 2027-11-02",
        "1 December,  2026-11-30, 2026-12-02",
        "8 December,  2026-12-07, 2026-12-09",
        "25 December, 2026-12-24, 2026-12-28"
    })
    void aHolidayOnTheSameDateEveryYearDoesNotCount(String holiday, LocalDate arrivedOn, LocalDate dueOn) {
        assertThat(NATIONAL.dueOn(arrivedOn, 1)).as(holiday).isEqualTo(dueOn);
    }

    /** Arrived on the Thursday before: due on Easter Monday, which is a working day */
    @ParameterizedTest(name = "Good Friday, the day after {0}")
    @CsvSource({
        "2024-03-28, 2024-04-01",
        "2025-04-17, 2025-04-21",
        "2026-04-02, 2026-04-06",
        "2027-03-25, 2027-03-29",
        "2035-03-22, 2035-03-26",
        "2038-04-22, 2038-04-26",
        "2049-04-15, 2049-04-19",
        "2076-04-16, 2076-04-20"
    })
    void goodFridayDoesNotCountInAnyYear(LocalDate arrivedOn, LocalDate dueOn) {
        assertThat(NATIONAL.dueOn(arrivedOn, 1)).isEqualTo(dueOn);
    }

    /** Arrived on the Wednesday before: due on the Friday after */
    @ParameterizedTest(name = "Corpus Christi, the day after {0}")
    @CsvSource({
        "2024-05-29, 2024-05-31",
        "2025-06-18, 2025-06-20",
        "2026-06-03, 2026-06-05",
        "2027-05-26, 2027-05-28",
        "2035-05-23, 2035-05-25",
        "2038-06-23, 2038-06-25",
        "2049-06-16, 2049-06-18",
        "2076-06-17, 2076-06-19"
    })
    void corpusChristiDoesNotCountInAnyYear(LocalDate arrivedOn, LocalDate dueOn) {
        assertThat(NATIONAL.dueOn(arrivedOn, 1)).isEqualTo(dueOn);
    }

    @ParameterizedTest(name = "Carnival, {1}")
    @CsvSource({"2026-02-16, 2026-02-17", "2027-02-08, 2027-02-09"})
    void carnivalIsAWorkingDay(LocalDate arrivedOn, LocalDate carnival) {
        assertThat(NATIONAL.dueOn(arrivedOn, 1)).isEqualTo(carnival);
    }

    /** Arrived on the Friday before: the Monday after is a working day */
    @ParameterizedTest(name = "{0}: arrived on {1}, due on {2}")
    @CsvSource({
        "Saturday 25 April,  2026-04-24, 2026-04-27",
        "Saturday 15 August, 2026-08-14, 2026-08-17",
        "Sunday 1 November,  2026-10-30, 2026-11-02"
    })
    void aHolidayOnAWeekendIsNotMovedToAnotherDay(String holiday, LocalDate arrivedOn, LocalDate dueOn) {
        assertThat(NATIONAL.dueOn(arrivedOn, 1)).as(holiday).isEqualTo(dueOn);
    }

    @ParameterizedTest(name = "{0}: arrived on {1}, due on {2}")
    @CsvSource({
        "Saturday,                2026-06-13, 2026-06-15",
        "Sunday,                  2026-06-14, 2026-06-15",
        "Corpus Christi Thursday, 2026-06-04, 2026-06-05"
    })
    void aRequestThatArrivesOnANonWorkingDayCountsFromTheNextWorkingDay(
            String arrival, LocalDate arrivedOn, LocalDate dueOn) {
        assertThat(NATIONAL.dueOn(arrivedOn, 1)).as(arrival).isEqualTo(dueOn);
    }

    @Test
    void holidaysAndWeekendsInTheMiddleOfADeadlineDoNotCount() {
        // 2, 3, 4, 7 and 9 December: not 1 and 8, which are holidays, nor the weekend of 5 and 6
        assertThat(NATIONAL.dueOn(day("2026-11-30"), 5)).isEqualTo(day("2026-12-09"));
    }

    @Test
    void aDeadlineGoesOnIntoTheNextYear() {
        // 24, 28, 29, 30 and 31 December, then 4, 5, 6, 7 and 8 January
        assertThat(NATIONAL.dueOn(day("2026-12-23"), 10)).isEqualTo(day("2027-01-08"));
    }

    @Test
    void theLongestDeadlineIsNinetyWorkingDays() {
        // 13 in June, 23 in July, 21 in August, 22 in September and 11 in October, without the 5th
        assertThat(NATIONAL.dueOn(day("2026-06-11"), 90)).isEqualTo(day("2026-10-16"));
    }

    @Test
    void aDeadlineIntoTheNextYearSkipsThatYearsGoodFriday() {
        // 10 in November, 20 in December, 20 in January, 20 in February and 20 in March, without
        // Good Friday, 26 March 2027
        assertThat(NATIONAL.dueOn(day("2026-11-16"), 90)).isEqualTo(day("2027-03-29"));
    }

    @Test
    void aDateTheOrganizationAddsDoesNotCount() {
        // Tuesday 12 May 2026, a municipal holiday
        WorkingDays workingDays = new WorkingDays(Set.of(day("2026-05-12")));

        assertThat(workingDays.dueOn(day("2026-05-11"), 1)).isEqualTo(day("2026-05-13"));
    }

    @Test
    void aMunicipalHolidayTheOrganizationDidNotAddIsAWorkingDay() {
        assertThat(NATIONAL.dueOn(day("2026-05-11"), 1)).isEqualTo(day("2026-05-12"));
    }

    @Test
    void aDateTheOrganizationAddsCountsAsAHolidayInThatYearOnly() {
        // Added for 2026: Wednesday 12 May 2027 is a working day
        WorkingDays workingDays = new WorkingDays(Set.of(day("2026-05-12")));

        assertThat(workingDays.dueOn(day("2027-05-11"), 1)).isEqualTo(day("2027-05-12"));
    }

    @Test
    void everyDateTheOrganizationAddsIsLeftOut() {
        // 13, 15 and 18 May: not 12 and 14, nor the weekend of 16 and 17
        WorkingDays workingDays = new WorkingDays(Set.of(day("2026-05-12"), day("2026-05-14")));

        assertThat(workingDays.dueOn(day("2026-05-11"), 3)).isEqualTo(day("2026-05-18"));
    }

    @Test
    void theNationalHolidaysStillDoNotCountWhenTheOrganizationAddsDates() {
        WorkingDays workingDays = new WorkingDays(Set.of(day("2026-05-12")));

        assertThat(workingDays.dueOn(day("2026-06-09"), 1)).isEqualTo(day("2026-06-11"));
    }

    @ParameterizedTest(name = "{0}: arrived on {2}, due on {3}")
    @CsvSource({
        "a Saturday,         2026-06-13, 2026-06-12, 2026-06-15",
        "a national holiday, 2026-06-10, 2026-06-09, 2026-06-11"
    })
    void aDateTheOrganizationAddsThatAlreadyDidNotCountChangesNothing(
            String added, LocalDate organizationHoliday, LocalDate arrivedOn, LocalDate dueOn) {
        WorkingDays workingDays = new WorkingDays(Set.of(organizationHoliday));

        assertThat(workingDays.dueOn(arrivedOn, 1)).as(added).isEqualTo(dueOn);
    }

    private static LocalDate day(String date) {
        return LocalDate.parse(date);
    }
}
