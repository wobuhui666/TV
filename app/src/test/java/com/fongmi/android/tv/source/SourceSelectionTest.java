package com.fongmi.android.tv.source;

import com.fongmi.android.tv.bean.Episode;
import com.fongmi.android.tv.bean.Flag;
import com.fongmi.android.tv.bean.Site;
import com.fongmi.android.tv.bean.Vod;

import org.junit.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

public class SourceSelectionTest {

    @Test
    public void groupsSameMovieFromMultipleSitesAndKeepsCandidates() {
        Vod first = vod("庆余年2", "site-a", "a");
        Vod second = vod("庆餘年 第二季", "site-b", "b");

        List<Vod> result = new SourceAggregator().aggregate(List.of(first, second));

        assertEquals(1, result.size());
        assertEquals(2, result.get(0).getSourceCount());
        assertEquals("site-b", result.get(0).getSourceCandidates().get(0).getSiteKey());
    }

    @Test
    public void mergePreservesVisibleRepresentativesAndAppendsNewGroups() {
        Vod first = vod("庆余年2", "site-a", "a");
        Vod same = vod("庆餘年 第二季", "site-b", "b");
        Vod next = vod("琅琊榜", "site-c", "c");
        List<Vod> result = new ArrayList<>(List.of(first));

        new SourceAggregator().mergeInto(result, List.of(same, next));

        assertSame(first, result.get(0));
        assertEquals(2, result.get(0).getSourceCount());
        assertSame(next, result.get(1));
    }

    @Test
    public void streamingSearchChangesOnlyExistingCardsThatGainDistinctSources() {
        SourceAggregator.Session session = new SourceAggregator.Session();
        Vod first = vod("庆余年2", "a", "1");
        Vod next = vod("琅琊榜", "b", "1");
        assertEquals(Set.of(), session.append(List.of(first, next)));

        Vod extra = vod("庆余年 第二季", "b", "1");
        extra.setSourceCandidates(List.of(vod("庆余年2", "c", "1")));
        Vod fresh = vod("三体", "a", "2");
        assertEquals(Set.of(0), session.append(List.of(extra, fresh, vod("三体", "b", "2"))));
        assertEquals(3, session.items().size());
        assertSame(first, session.items().get(0));
        assertSame(next, session.items().get(1));
        assertSame(fresh, session.items().get(2));
        assertEquals(List.of("a", "b", "c"), first.getSourceOptions().stream().map(Vod::getSiteKey).toList());
        assertEquals(2, fresh.getSourceCount());
        assertEquals(Set.of(), session.append(List.of(vod("庆余年2", "b", "1"), vod("", "a", "2"))));
        assertEquals(3, first.getSourceCount());
    }

    @Test
    public void lateBatchDoesNotParseEarlierCardsAgain() {
        SourceAggregator.Session session = new SourceAggregator.Session();
        int[] reads = {0};
        Vod first = new Vod() {
            @Override public String getName() {
                reads[0]++;
                return "庆余年";
            }
        };
        session.append(List.of(first));
        reads[0] = 0;
        session.append(List.of(vod("庆余年", "b", "1"), vod("三体", "c", "1")));
        assertEquals(0, reads[0]);
        assertEquals(2, first.getSourceCount());
    }

    @Test
    public void selectsOnlyLineWithTargetEpisode() {
        Vod source = vod("庆余年2", "site-a", "a");
        Flag empty = new Flag("broken");
        empty.getEpisodes().add(Episode.create("01", "broken"));
        Flag playable = new Flag("playable");
        playable.getEpisodes().add(Episode.create("01", "ok"));
        playable.getEpisodes().add(Episode.create("02", "ok2"));
        source.setFlags(List.of(empty, playable));

        SmartSourceSelector.FlagSelection selected = SmartSourceSelector.selectFlag(source, EpisodeTarget.of(2), "", new SourceReliabilityStore(new HashMap<>()));

        assertSame(playable, selected.flag());
        assertEquals("ok2", selected.episode().getUrl());
    }

    @Test
    public void reliabilityOnlyChangesOrderWithinMatchingSources() {
        Vod first = vod("同名", "site-a", "a");
        Vod second = vod("同名", "site-b", "b");
        addEpisode(first, "01", "a1");
        addEpisode(second, "01", "b1");
        SourceReliabilityStore store = new SourceReliabilityStore(new HashMap<>());
        store.recordFailure(first);

        assertSame(second, SmartSourceSelector.selectSource(List.of(first, second), EpisodeTarget.of(1), "other", store));
    }

    @Test
    public void preservesFirstSourceWhenMatchingScoresTie() {
        Vod first = vod("Show", "site-a", "a");
        Vod second = vod("Show", "site-b", "b");
        addEpisode(first, "01", "a1");
        addEpisode(second, "01", "b1");

        assertSame(first, SmartSourceSelector.selectSource(List.of(first, second), EpisodeTarget.of(1), "other", null));
        assertSame(second, SmartSourceSelector.selectSource(List.of(second, first), EpisodeTarget.of(1), "other", null));
    }

    @Test
    public void preservesFirstLineWhenMatchingScoresTie() {
        Vod source = vod("Show", "site-a", "a");
        Flag first = new Flag("first");
        Flag second = new Flag("second");
        first.getEpisodes().add(Episode.create("01", "a1"));
        second.getEpisodes().add(Episode.create("01", "b1"));
        source.setFlags(List.of(first, second));

        assertSame(first, SmartSourceSelector.selectFlag(source, EpisodeTarget.of(1), "", null).flag());
        source.setFlags(List.of(second, first));
        assertSame(second, SmartSourceSelector.selectFlag(source, EpisodeTarget.of(1), "", null).flag());
    }

    @Test
    public void allowsUndetailedCandidateForDeferredEpisodeValidation() {
        Vod missing = vod("同名", "site-a", "a");
        Vod pending = vod("同名", "site-b", "b");
        addEpisode(missing, "01", "a1");

        assertSame(pending, SmartSourceSelector.selectSource(List.of(missing, pending), EpisodeTarget.of(2), "other", new SourceReliabilityStore(new HashMap<>())));
    }

    @Test
    public void prefersCurrentReleaseOverLongerAlternativeLine() {
        Vod source = vod("Show", "site-a", "a");
        Flag other = new Flag("preferred-but-other-release");
        other.getEpisodes().add(Episode.create("[Other] Show - 01 [720p].mp4", "other-1"));
        other.getEpisodes().add(Episode.create("[Other] Show - 02 [720p].mp4", "other-2"));
        Flag same = new Flag("same-release");
        Episode sameEpisode = Episode.create("[ANi] Show - 01 [1080p].mp4", "same-1");
        same.getEpisodes().add(sameEpisode);
        source.setFlags(List.of(other, same));
        EpisodeTarget target = EpisodeTarget.of(Episode.create("[ANi] Show - 01 [1080p].mp4", "old-url"));

        assertSame(same, SmartSourceSelector.selectFlag(source, target, other.getFlag(), null).flag());
        assertSame(sameEpisode, SmartSourceSelector.selectFlag(source, target, other.getFlag(), null).episode());
    }

    @Test
    public void modesKeepLegacyAndGroupedBehaviorSeparate() {
        assertEquals(false, SourceSelectionPolicies.forMode(SourceSelectionMode.LEGACY).groupResults());
        assertEquals(true, SourceSelectionPolicies.forMode(SourceSelectionMode.GROUP_ONLY).groupResults());
        assertEquals(false, SourceSelectionPolicies.forMode(SourceSelectionMode.GROUP_ONLY).smartFallback());
        assertEquals(true, SourceSelectionPolicies.forMode(SourceSelectionMode.SMART).smartFallback());
    }

    private static Vod vod(String name, String site, String id) {
        Vod vod = new Vod();
        vod.setName(name);
        vod.setSite(Site.get(site, site));
        vod.setId(id);
        return vod;
    }

    private static void addEpisode(Vod vod, String name, String url) {
        Flag flag = new Flag("main");
        flag.getEpisodes().add(Episode.create(name, url));
        vod.setFlags(List.of(flag));
    }
}
