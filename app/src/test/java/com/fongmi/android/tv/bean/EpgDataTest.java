package com.fongmi.android.tv.bean;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

public class EpgDataTest {

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    private static long time(String value) {
        return LocalDateTime.parse(value).atZone(ZONE).toInstant().toEpochMilli();
    }

    private static EpgData data(long startTime, long endTime) {
        EpgData data = new EpgData();
        data.setStartTime(startTime);
        data.setEndTime(endTime);
        return data;
    }

    private static Channel channel(String... jsonDays) {
        Channel channel = new Channel();
        for (String json : jsonDays) channel.setData(Epg.objectFrom(json, "key", ZONE));
        return channel;
    }

    @Test
    public void validRangeAllowsNormalProgram() {
        assertTrue(data(time("2026-12-16T19:00"), time("2026-12-16T19:30")).isValidRange());
    }

    @Test
    public void validRangeAllowsCrossMidnightProgram() {
        assertTrue(data(time("2026-12-15T23:05"), time("2026-12-16T00:05")).isValidRange());
    }

    @Test
    public void validRangeRejectsFailedEndParse() {
        assertFalse(data(time("2026-12-16T19:00"), 0).isValidRange());
    }

    @Test
    public void validRangeRejectsFailedStartParse() {
        assertFalse(data(0, time("2026-12-16T19:30")).isValidRange());
    }

    @Test
    public void validRangeRejectsReversedRange() {
        assertFalse(data(time("2026-12-16T19:30"), time("2026-12-16T19:00")).isValidRange());
    }

    @Test
    public void validRangeRejectsZeroLengthRange() {
        long time = time("2026-12-16T19:00");
        assertFalse(data(time, time).isValidRange());
    }

    @Test
    public void emptyPrefetchDoesNotBlockTheNextDaysSchedule() {
        String date = "2026-12-17";
        Channel channel = new Channel();
        for (String json : List.of("{}", "{\"epg_data\":[]}", "{\"date\":\"2026-12-17\",\"epg_data\":[]}")) {
            assertTrue(Epg.parseDays(json, "key", date, ZONE).isEmpty());
            assertTrue(Epg.parseDays(json, "key", ZONE).isEmpty());
            channel.setData(Epg.objectFrom(json, "key", date, ZONE));
        }
        assertTrue(channel.getDataList().isEmpty());

        String schedule = """
                {"epg_data":[{"title":"News","start":"10:00","end":"10:30"}]}
                """;
        Epg.parseDays(schedule, "key", date, ZONE).forEach(channel::setData);
        assertEquals(1, channel.getDataList().size());
        assertEquals(date, channel.getDataList().get(0).getDate());
        assertEquals(time("2026-12-17T10:00"), channel.getDataList().get(0).getList().get(0).getStartTime());
    }

    @Test
    public void emptyRefreshKeepsDatedAndUndatedSchedules() {
        Channel channel = channel("""
                {"date":"2026-12-17","epg_data":[{"title":"News","start":"10:00","end":"10:30"}]}
                """, """
                {"epg_data":[{"title":"Film","start":"2026-12-17 11:00","end":"2026-12-17 12:00"}]}
                """);
        channel.setData(Epg.objectFrom("{\"epg_data\":[]}", "key", "2026-12-17", ZONE));
        channel.setData(Epg.objectFrom("{\"epg_data\":[]}", "key", ZONE));
        channel.setXmlData(List.of(Epg.createXml("key", "2026-12-17")), true);

        Epg day = channel.getData(ZONE, LocalDate.of(2026, 12, 17));
        assertEquals(2, day.getList().size());
        assertEquals("News", day.getList().get(0).getTitle());
        assertEquals("Film", day.getList().get(1).getTitle());
    }

    @Test
    public void headerDifferentDayStillFindsProgramByActualDate() {
        Channel channel = channel("{\"date\":\"2026-12-16\",\"epg_data\":[{\"title\":\"News\",\"start\":\"2026-12-17 10:00\",\"end\":\"2026-12-17 10:30\"}]}");
        Epg day = channel.getData(ZONE, LocalDate.of(2026, 12, 17));
        assertEquals(1, day.getList().size());
        assertEquals("News", day.getList().get(0).getTitle());
        assertEquals(time("2026-12-17T10:00"), day.getList().get(0).getStartTime());
        assertEquals(time("2026-12-17T10:30"), day.getList().get(0).getEndTime());
        assertTrue(channel.getData(ZONE, LocalDate.of(2026, 12, 16)).getList().isEmpty());
    }

    @Test
    public void invalidStartDoesNotStealCurrentProgram() {
        Channel channel = channel("{\"date\":\"2026-12-16\",\"epg_data\":[{\"title\":\"Bad\",\"start\":\"2026-02-30 08:00\",\"end\":\"2026-12-16 20:00\"},{\"title\":\"Now\",\"start\":\"2026-12-16 19:00\",\"end\":\"2026-12-16 20:00\"}]}");
        Epg day = channel.getData(ZONE, LocalDate.of(2026, 12, 16)).selected(time("2026-12-16T19:30"));
        assertEquals("Now", day.getEpgData().getTitle());
        assertEquals(1, day.getInRange(time("2026-12-16T19:30")));
    }

    @Test
    public void crossDaySameNameProgramsAreDistinguishable() {
        Channel channel = channel(
                "{\"date\":\"2026-12-15\",\"epg_data\":[{\"title\":\"News\",\"start\":\"2026-12-15 10:00\",\"end\":\"2026-12-15 10:30\"}]}",
                "{\"date\":\"2026-12-16\",\"epg_data\":[{\"title\":\"News\",\"start\":\"2026-12-16 10:00\",\"end\":\"2026-12-16 10:30\"}]}");
        EpgData yesterday = channel.getData(ZONE, LocalDate.of(2026, 12, 15)).getList().get(0);
        EpgData today = channel.getData(ZONE, LocalDate.of(2026, 12, 16)).getList().get(0);
        assertEquals("12-15 10:00 ~ 10:30", yesterday.getTime());
        assertEquals("12-16 10:00 ~ 10:30", today.getTime());
        assertEquals(time("2026-12-15T10:00"), yesterday.getStartTime());
        assertEquals(time("2026-12-15T10:30"), yesterday.getEndTime());
        assertEquals(time("2026-12-16T10:00"), today.getStartTime());
        assertEquals(time("2026-12-16T10:30"), today.getEndTime());
    }

    @Test
    public void reversedFullDateTimeKeepsParsedEnd() {
        Channel channel = channel("""
                {"date":"2026-12-16","epg_data":[
                  {"title":"Reversed","start":"2026-12-16 19:30","end":"2026-12-16 19:00"}
                ]}
                """);
        EpgData data = channel.getData(ZONE, LocalDate.of(2026, 12, 16)).getList().get(0);
        assertEquals(time("2026-12-16T19:00"), data.getEndTime());
        assertFalse(data.isValidRange());
    }

    @Test
    public void crossMidnightProgramAppearsOnBothDays() {
        Channel channel = channel("{\"date\":\"2026-12-15\",\"epg_data\":[{\"title\":\"Late\",\"start\":\"2026-12-15 23:00\",\"end\":\"2026-12-16 00:30\"}]}");
        assertEquals(1, channel.getData(ZONE, LocalDate.of(2026, 12, 15)).getList().size());
        EpgData nextDay = channel.getData(ZONE, LocalDate.of(2026, 12, 16)).getList().get(0);
        assertEquals("12-15 23:00 ~ 12-16 00:30", nextDay.getTime());
    }

    @Test
    public void relativeLabelsShowBothDaysWhenProgramCrossesMidnight() {
        EpgData data = new EpgData();
        data.setStart("2026-12-20 23:30");
        data.setEnd("2026-12-21 00:30");
        assertEquals("昨天 23:30 ~ 今天 00:30", data.getTime(day -> day.getDayOfMonth() == 20 ? "昨天" : "今天"));
        assertEquals("12-20 23:30 ~ 12-21 00:30", data.getTime());
    }

    @Test
    public void relativeLabelReplacesDateOnlyWhenDateIsValid() {
        EpgData data = new EpgData();
        data.setStart("2026-12-21 10:00:00");
        data.setEnd("2026-12-21 10:30");
        assertEquals("今天 10:00 ~ 10:30", data.getTime(day -> "今天"));

        data.setStart("2026-02-30 10:00");
        data.setEnd("24:00:00");
        assertEquals("2026-02-30 10:00 ~ 24:00", data.getTime(day -> "今天"));
    }

    @Test
    public void crossMidnightSameNameTwoDaysBothKept() {
        Channel channel = channel(
                "{\"date\":\"2026-12-16\",\"epg_data\":[{\"title\":\"Night News\",\"start\":\"23:00\",\"end\":\"00:30\"}]}",
                "{\"date\":\"2026-12-17\",\"epg_data\":[{\"title\":\"Night News\",\"start\":\"23:00\",\"end\":\"00:30\"}]}");
        Epg day = channel.getData(ZONE, LocalDate.of(2026, 12, 17)).selected(time("2026-12-17T23:15"));
        assertEquals(2, day.getList().size());
        assertEquals(time("2026-12-16T23:00"), day.getList().get(0).getStartTime());
        assertEquals(time("2026-12-17T00:30"), day.getList().get(0).getEndTime());
        assertEquals(time("2026-12-17T23:00"), day.getList().get(1).getStartTime());
        assertEquals(time("2026-12-18T00:30"), day.getList().get(1).getEndTime());
        assertFalse(day.getList().get(0).equals(day.getList().get(1)));
        assertEquals(time("2026-12-17T23:00"), day.getEpgData().getStartTime());
        assertEquals(1, day.getInRange(time("2026-12-17T23:15")));
    }

    @Test
    public void multiDayJsonHistoryRowKeptInPanelList() {
        Channel channel = channel("{\"date\":\"2026-12-17\",\"epg_data\":[{\"title\":\"News\",\"start\":\"2026-12-16 10:00\",\"end\":\"2026-12-16 10:30\"},{\"title\":\"News\",\"start\":\"2026-12-17 10:00\",\"end\":\"2026-12-17 10:30\"}]}");
        Epg day = channel.getData(ZONE, LocalDate.of(2026, 12, 17)).selected(time("2026-12-17T10:15"));
        assertEquals(2, day.getList().size());
        EpgData yesterday = day.getList().get(0);
        EpgData today = day.getList().get(1);
        assertEquals("12-16 10:00 ~ 10:30", yesterday.getTime());
        assertEquals("12-17 10:00 ~ 10:30", today.getTime());
        assertEquals(time("2026-12-16T10:00"), yesterday.getStartTime());
        assertEquals(time("2026-12-16T10:30"), yesterday.getEndTime());
        assertEquals(time("2026-12-17T10:00"), today.getStartTime());
        assertEquals(time("2026-12-17T10:30"), today.getEndTime());
        assertTrue(yesterday.isValidRange());
        assertTrue(today.isValidRange());
        assertFalse(yesterday.equals(today));
        assertEquals(time("2026-12-17T10:00"), day.getEpgData().getStartTime());
        yesterday.setSelected(yesterday);
        today.setSelected(yesterday);
        assertTrue(yesterday.isSelected());
        assertFalse(today.isSelected());
    }

    @Test
    public void multiDayJsonHeaderFirstDayHistoryRowKeptOnSecondDay() {
        Channel channel = channel("{\"date\":\"2026-12-17\",\"epg_data\":[{\"title\":\"News\",\"start\":\"2026-12-17 10:00\",\"end\":\"2026-12-17 10:30\"},{\"title\":\"News\",\"start\":\"2026-12-18 10:00\",\"end\":\"2026-12-18 10:30\"}]}");
        Epg day = channel.getData(ZONE, LocalDate.of(2026, 12, 18)).selected(time("2026-12-18T10:15"));
        assertEquals(2, day.getList().size());
        EpgData firstDay = day.getList().get(0);
        EpgData secondDay = day.getList().get(1);
        assertEquals("12-17 10:00 ~ 10:30", firstDay.getTime());
        assertEquals("12-18 10:00 ~ 10:30", secondDay.getTime());
        assertEquals(time("2026-12-17T10:00"), firstDay.getStartTime());
        assertEquals(time("2026-12-17T10:30"), firstDay.getEndTime());
        assertEquals(time("2026-12-18T10:00"), secondDay.getStartTime());
        assertEquals(time("2026-12-18T10:30"), secondDay.getEndTime());
        assertFalse(firstDay.equals(secondDay));
        assertEquals(time("2026-12-18T10:00"), day.getEpgData().getStartTime());
        assertEquals(1, day.getInRange(time("2026-12-18T10:15")));
        firstDay.setSelected(firstDay);
        secondDay.setSelected(firstDay);
        assertTrue(firstDay.isSelected());
        assertFalse(secondDay.isSelected());
    }

    @Test
    public void separateDailyTableYesterdayFinishedRowNotCarriedIntoToday() {
        Channel channel = channel(
                "{\"date\":\"2026-12-17\",\"epg_data\":[{\"title\":\"Morning\",\"start\":\"2026-12-17 10:00\",\"end\":\"2026-12-17 10:30\"},{\"title\":\"Late\",\"start\":\"2026-12-17 23:00\",\"end\":\"2026-12-18 00:30\"}]}",
                "{\"date\":\"2026-12-18\",\"epg_data\":[{\"title\":\"Today\",\"start\":\"2026-12-18 10:00\",\"end\":\"2026-12-18 10:30\"}]}");
        Epg day = channel.getData(ZONE, LocalDate.of(2026, 12, 18));
        assertEquals(2, day.getList().size());
        assertEquals("Late", day.getList().get(0).getTitle());
        assertEquals(time("2026-12-17T23:00"), day.getList().get(0).getStartTime());
        assertEquals(time("2026-12-18T00:30"), day.getList().get(0).getEndTime());
        assertEquals("Today", day.getList().get(1).getTitle());
        assertEquals(time("2026-12-18T10:00"), day.getList().get(1).getStartTime());
    }

    @Test
    public void separateOldTableHistoryRowNotCarriedIntoToday() {
        Channel channel = channel(
                "{\"date\":\"2026-12-17\",\"epg_data\":[{\"title\":\"News\",\"start\":\"2026-12-17 10:00\",\"end\":\"2026-12-17 10:30\"}]}",
                "{\"date\":\"2026-12-18\",\"epg_data\":[{\"title\":\"News\",\"start\":\"2026-12-18 10:00\",\"end\":\"2026-12-18 10:30\"}]}");
        Epg day = channel.getData(ZONE, LocalDate.of(2026, 12, 18));
        assertEquals(1, day.getList().size());
        assertEquals(time("2026-12-18T10:00"), day.getList().get(0).getStartTime());
    }

    @Test
    public void onlyDatedJsonGuidesIncludeTheFollowingDay() {
        LocalDate today = LocalDate.now(ZONE);
        LocalDate tomorrow = today.plusDays(1);
        Channel channel = channel("{\"date\":\"" + today + "\",\"epg_data\":["
                + "{\"title\":\"Today\",\"start\":\"" + today + " 10:00\",\"end\":\"" + today + " 10:30\"},"
                + "{\"title\":\"Tomorrow\",\"start\":\"" + tomorrow + " 10:00\",\"end\":\"" + tomorrow + " 10:30\"}]}");
        channel.setEpg("https://example.org/epg.json");

        Epg guide = channel.getGuide(ZONE);

        assertEquals(1, guide.getList().size());
        assertEquals("Today", guide.getList().get(0).getTitle());
        channel.setEpg("https://example.org/epg/{date}.json");
        assertEquals(2, channel.getGuide(ZONE).getList().size());
    }
}
