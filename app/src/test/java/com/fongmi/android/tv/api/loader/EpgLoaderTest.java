package com.fongmi.android.tv.api.loader;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.fongmi.android.tv.Constant;
import com.fongmi.android.tv.bean.Catchup;
import com.fongmi.android.tv.bean.Channel;
import com.fongmi.android.tv.bean.Epg;

import org.junit.Test;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

public class EpgLoaderTest {

    private static final String PROGRAM = """
            {"epg_data":[{"title":"News","start":"10:00","end":"10:30"}]}
            """;

    private static EpgLoader loader(int historyDays) {
        return new EpgLoader(channel(historyDays), ZoneOffset.UTC);
    }

    private static Channel channel(int historyDays) {
        Channel channel = Channel.create("News");
        channel.setEpg("https://example.org/{date}");
        Catchup catchup = Catchup.create();
        catchup.setSource("?start={utc:}");
        catchup.setDays(String.valueOf(historyDays));
        channel.setCatchup(catchup);
        return channel;
    }

    @Test
    public void retriesOnlyEmptyCachedDayAndReusesTheNewSchedule() {
        Channel channel = channel(1);
        EpgLoader loader = new EpgLoader(channel, ZoneOffset.UTC);
        LocalDate today = LocalDate.parse(loader.getGuide().getDate());
        String missing = today.plusDays(1).toString();
        channel.setDataList(List.of(
                Epg.objectFrom(PROGRAM, "News", today.toString(), ZoneOffset.UTC),
                Epg.objectFrom(PROGRAM, "News", today.minusDays(1).toString(), ZoneOffset.UTC),
                Epg.create("News", missing)));
        List<String> requests = new ArrayList<>();
        for (String result : List.of("{\"epg_data\":[]}", PROGRAM, PROGRAM)) {
            loader.loadDated(() -> {}, (url, deadline) -> {
                requests.add(url);
                return result;
            }, () -> 0L);
        }

        assertEquals(List.of("https://example.org/" + missing, "https://example.org/" + missing), requests);
        assertEquals(3, channel.getDataList().size());
        assertTrue(channel.getDataList().stream().allMatch(day -> !day.getList().isEmpty()));
    }

    @Test
    public void capsHistoryAndKeepsPriorityDaysFirst() {
        List<LocalDate> days = new ArrayList<>();
        AtomicInteger updates = new AtomicInteger();
        loader(Integer.MAX_VALUE).loadDated(updates::incrementAndGet, (url, deadline) -> {
            days.add(LocalDate.parse(url.substring(url.lastIndexOf('/') + 1)));
            return PROGRAM;
        }, () -> 0L);

        assertEquals(33, days.size());
        assertEquals(33, updates.get());
        LocalDate today = days.get(0);
        assertEquals(today.minusDays(1), days.get(1));
        assertEquals(today.plusDays(1), days.get(2));
        assertEquals(today.minusDays(31), days.get(32));
    }

    @Test
    public void stopsAfterThreeFailedRequestsAndResetsOnSuccess() {
        List<String> responses = List.of("", "", PROGRAM, "", "{\"epg_data\":[]}", "{}", PROGRAM);
        AtomicInteger requests = new AtomicInteger();
        AtomicInteger updates = new AtomicInteger();
        loader(7).loadDated(updates::incrementAndGet,
                (url, deadline) -> responses.get(requests.getAndIncrement()), () -> 0L);

        assertEquals(6, requests.get());
        assertEquals(1, updates.get());
    }

    @Test
    public void clipsLastRequestToTotalBudgetAndStopsAtDeadline() {
        AtomicLong now = new AtomicLong();
        List<Long> deadlines = new ArrayList<>();
        loader(31).loadDated(() -> {}, (url, deadline) -> {
            deadlines.add(deadline);
            now.set(Math.min(deadline, now.get() + TimeUnit.SECONDS.toNanos(4)));
            return PROGRAM;
        }, now::get);

        assertEquals(8, deadlines.size());
        assertEquals(TimeUnit.MILLISECONDS.toNanos(Constant.TIMEOUT_EPG - 500), deadlines.get(0).longValue());
        assertEquals(TimeUnit.SECONDS.toNanos(30), deadlines.get(7).longValue());
    }

    @Test
    public void synchronousLoadRetainsShortBudget() {
        AtomicLong now = new AtomicLong();
        AtomicInteger requests = new AtomicInteger();
        loader(31).loadDated(null, (url, deadline) -> {
            requests.incrementAndGet();
            now.set(deadline);
            return PROGRAM;
        }, now::get);

        assertEquals(1, requests.get());
        assertEquals(TimeUnit.MILLISECONDS.toNanos(Constant.TIMEOUT_EPG - 500), now.get());
    }

    @Test
    public void cancellationDuringReadDiscardsResultAndStopsRequests() {
        EpgLoader loader = loader(7);
        AtomicInteger requests = new AtomicInteger();
        loader.loadDated(() -> {}, (url, deadline) -> {
            requests.incrementAndGet();
            loader.cancel();
            return PROGRAM;
        }, () -> 0L);

        assertEquals(1, requests.get());
        assertTrue(loader.getGuide().getList().isEmpty());
    }
}
