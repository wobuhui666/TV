package com.fongmi.android.tv.source;

import com.fongmi.android.tv.bean.Vod;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class SourceAggregator {

    public List<Vod> aggregate(Collection<Vod> items) {
        Session session = new Session();
        session.append(items);
        return session.items;
    }

    public void mergeInto(List<Vod> aggregate, Collection<Vod> items) {
        if (aggregate == null || items == null) return;
        Session session = new Session();
        session.append(aggregate);
        session.append(items);
        aggregate.clear();
        aggregate.addAll(session.items);
    }

    public int sourceCount(Vod item) {
        return item == null ? 0 : item.getSourceOptions().size();
    }

    /** Append-only index for one search. A different keyword or filter starts a fresh session. */
    public static final class Session {
        private final Map<MediaIdentity, Integer> positions = new HashMap<>();
        private final List<Vod> items = new ArrayList<>();

        public List<Vod> items() {
            return Collections.unmodifiableList(items);
        }

        /** Only old cards with a changed source count need a presenter update. */
        public Set<Integer> append(Collection<Vod> batch) {
            if (batch == null || batch.isEmpty()) return Set.of();
            int previousSize = items.size();
            Set<Integer> changed = new LinkedHashSet<>();
            for (Vod item : batch) {
                if (item == null || item.getName().isEmpty()) continue;
                // Snapshot the options before promoting an incoming item to a representative.
                for (Vod option : item.getSourceOptions()) {
                    if (option == null || option.getName().isEmpty()) continue;
                    MediaIdentity key = MediaMatcher.identity(option);
                    Integer position = positions.get(key);
                    if (position == null) {
                        positions.put(key, items.size());
                        option.setSourceCandidates(new ArrayList<>());
                        items.add(option);
                    } else if (addCandidate(items.get(position), option) && position < previousSize) {
                        changed.add(position);
                    }
                }
            }
            return changed;
        }
    }

    private static boolean addCandidate(Vod representative, Vod candidate) {
        if (sameSource(representative, candidate)) return false;
        for (Vod option : representative.getSourceCandidates()) if (sameSource(option, candidate)) return false;
        candidate.setSourceCandidates(null);
        representative.getSourceCandidates().add(candidate);
        return true;
    }

    private static boolean sameSource(Vod first, Vod second) {
        return first.getSiteKey().equals(second.getSiteKey()) && first.getId().equals(second.getId());
    }
}
