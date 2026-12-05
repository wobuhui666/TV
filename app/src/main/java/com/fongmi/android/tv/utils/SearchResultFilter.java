package com.fongmi.android.tv.utils;

import androidx.annotation.NonNull;

import com.fongmi.android.tv.bean.Result;
import com.fongmi.android.tv.bean.Vod;
import com.fongmi.android.tv.source.MediaMatcher;
import com.fongmi.android.tv.source.SearchRelevance;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/** Removes site-side fuzzy matches that do not contain the requested title. */
public final class SearchResultFilter {

    private SearchResultFilter() {
    }

    @NonNull
    public static Result apply(@NonNull Result result, String keyword) {
        return apply(result, keyword, 0);
    }

    /** Mode zero deliberately retains the previously shipped matching behavior. */
    @NonNull
    public static Result apply(@NonNull Result result, String keyword, int mode) {
        if (keyword == null || keyword.trim().isEmpty() || result.getList().isEmpty()) return result;
        Predicate<Vod> matches = matcher(keyword, mode);
        List<Vod> filtered = new ArrayList<>();
        for (Vod item : result.getList()) {
            if (matches.test(item)) filtered.add(item);
        }
        result.setList(filtered);
        return result;
    }

    public static Predicate<Vod> matcher(String keyword, int mode) {
        if (mode != 1 && mode != 2) return item -> MediaMatcher.queryMatches(keyword, item);
        SearchRelevance.Query query = SearchRelevance.Query.of(keyword);
        return item -> SearchRelevance.evaluate(item, query).matchesMode(mode);
    }
}
