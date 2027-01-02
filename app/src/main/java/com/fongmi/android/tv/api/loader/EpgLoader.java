package com.fongmi.android.tv.api.loader;

import static com.fongmi.android.tv.bean.Channel.EPG_DATE;

import android.util.Log;

import com.fongmi.android.tv.Constant;
import com.fongmi.android.tv.bean.Channel;
import com.fongmi.android.tv.bean.Epg;
import com.fongmi.android.tv.utils.Formatters;
import com.github.catvod.net.OkHttp;

import java.io.IOException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.BiFunction;
import java.util.function.LongSupplier;

import okhttp3.Call;
import okhttp3.Response;

public final class EpgLoader {

    private static final String TAG = EpgLoader.class.getSimpleName();
    private static final long REQUEST_BUDGET = TimeUnit.MILLISECONDS.toNanos(Constant.TIMEOUT_EPG - 500);
    private static final long GUIDE_BUDGET = TimeUnit.SECONDS.toNanos(30);
    private static final int MAX_HISTORY_DAYS = 31;
    private static final int MAX_CONSECUTIVE_FAILURES = 3;

    private final Channel channel;
    private final ZoneId zoneId;
    private final LocalDate today;
    private final String source;
    private final int line;
    private volatile boolean cancelled;
    private Call call;

    public EpgLoader(Channel channel, ZoneId zoneId) {
        this.channel = channel;
        this.zoneId = zoneId;
        this.today = LocalDate.now(zoneId);
        this.source = channel.getEpg();
        this.line = channel.getIndex();
    }

    public boolean matches(Channel item, ZoneId zoneId) {
        return channel == item && line == item.getIndex() && source.equals(item.getEpg()) && this.zoneId.equals(zoneId) && today.equals(LocalDate.now(zoneId));
    }

    public synchronized void cancel() {
        cancelled = true;
        if (call != null) call.cancel();
    }

    public Epg load() {
        load(null);
        return getGuide().selected();
    }

    public Epg getGuide() {
        return channel.getGuide(zoneId);
    }

    public void load(Runnable onUpdate) {
        if (!canLoad() || !source.startsWith("http")) return;
        try {
            if (source.contains(EPG_DATE)) loadDated(onUpdate, this::read, System::nanoTime);
            else loadShared(onUpdate);
        } catch (IllegalArgumentException e) {
            Log.w(TAG, "Invalid EPG URL", e);
        }
    }

    void loadDated(Runnable onUpdate, BiFunction<String, Long, String> reader, LongSupplier nanoTime) {
        long deadline = nanoTime.getAsLong() + (onUpdate == null ? REQUEST_BUDGET : GUIDE_BUDGET);
        int historyDays = Math.min(channel.getEpgHistoryDays(), MAX_HISTORY_DAYS);
        List<LocalDate> dates = new ArrayList<>(List.of(today, today.minusDays(1), today.plusDays(1)));
        for (int offset = 2; offset <= historyDays; offset++) dates.add(today.minusDays(offset));

        int failures = 0;
        for (LocalDate day : dates) {
            if (!canLoad()) break;
            String date = day.format(Formatters.DATE);
            if (hasDay(date)) continue;
            long now = nanoTime.getAsLong();
            long remaining = deadline - now;
            if (remaining <= 0) break;
            String response = reader.apply(source.replace(EPG_DATE, date), now + Math.min(remaining, REQUEST_BUDGET));
            if (!canLoad()) break;
            if (!response.isEmpty() && saveDay(Epg.parseDays(response, channel.getTvgId(), date, zoneId), date, historyDays > 0)) {
                failures = 0;
                publish(onUpdate);
            } else if (++failures >= MAX_CONSECUTIVE_FAILURES) {
                break;
            }
        }
    }

    private synchronized boolean saveDay(List<Epg> days, String date, boolean matchDate) {
        if (!canLoad()) return false;
        for (Epg epg : days) {
            if (!matchesDay(epg, date, matchDate)) continue;
            channel.setData(epg);
            return true;
        }
        return false;
    }

    private boolean matchesDay(Epg epg, String date, boolean matchDate) {
        if (epg.getDate().isEmpty()) return false;
        if (matchDate || epg.isXml()) return epg.equal(date);
        return true;
    }

    private void loadShared(Runnable onUpdate) {
        if (hasDay(today.minusDays(1).toString()) && hasDay(today.toString()) && hasDay(today.plusDays(1).toString())) return;
        String response = read(source, System.nanoTime() + REQUEST_BUDGET);
        if (!canLoad() || response.isEmpty()) return;
        if (saveShared(Epg.parseDays(response, channel.getTvgId(), zoneId))) publish(onUpdate);
    }

    private synchronized boolean saveShared(List<Epg> days) {
        if (days.isEmpty() || !canLoad()) return false;
        if (days.get(0).isXml()) channel.setXmlData(days, false);
        else channel.setData(days.get(0));
        return true;
    }

    private void publish(Runnable onUpdate) {
        if (onUpdate != null && canLoad()) onUpdate.run();
    }

    private boolean hasDay(String date) {
        return channel.getDataList().stream().anyMatch(epg -> epg.equal(date) && !epg.getList().isEmpty());
    }

    private boolean canLoad() {
        return !cancelled && !Thread.currentThread().isInterrupted();
    }

    private String read(String url, long deadline) {
        Call request = OkHttp.newCall(url);
        request.timeout().deadlineNanoTime(deadline);
        synchronized (this) {
            if (!canLoad()) return "";
            call = request;
        }
        try (Response response = request.execute()) {
            if (response.isSuccessful()) return response.body().string();
            Log.w(TAG, "EPG request returned HTTP " + response.code());
            return "";
        } catch (IOException e) {
            if (canLoad()) Log.w(TAG, "EPG request failed", e);
            return "";
        } finally {
            synchronized (this) {
                call = null;
            }
        }
    }
}
