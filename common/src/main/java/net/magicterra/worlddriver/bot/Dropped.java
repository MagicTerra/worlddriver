package net.magicterra.worlddriver.bot;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import net.magicterra.worlddriver.api.methods.bot.CombatContracts;
import net.magicterra.worlddriver.game.observe.EffectLedger;

/**
 * An action's own share of what the effect events recorded, for its result: the drops of the blocks a mine broke, and
 * what a fight did to each entity it swung at. Read from the server's {@link EffectLedger}, so a client joined to a
 * remote server, which has none, gets empty lists. The ids are the ones block.break, entity.death and item.* use.
 *
 * @param drops the item entities dropped, the first 256
 * @param left of those, the ones still on the ground, a merged one given as the one it joined
 */
record Dropped(List<Integer> drops, List<Integer> left) {
    private static final int MOST_DROPS = 256;

    private static final int MOST_STRUCK = 64;

    /** Where an action begins reading the ledger: its body's entity id and the ledger's mark when it started. */
    record Since(int body, long mark) {}

    /** The drops of the breaks the body made since the action began that {@code kind} accepts. */
    static Dropped byBreaks(Since since, Predicate<EffectLedger.Broke> kind) {
        List<Integer> drops = new ArrayList<>();
        for (EffectLedger.Broke b : EffectLedger.brokeBy(since.body(), since.mark(), kind)) {
            drops.addAll(b.drops());
        }
        return of(drops);
    }

    /** Each entity the body tried to hurt since the action began, first struck first. */
    static List<CombatContracts.Struck> struck(Since since) {
        Map<Integer, List<EffectLedger.Hit>> byTarget = new LinkedHashMap<>();
        for (EffectLedger.Hit h : EffectLedger.hitsBy(since.body(), since.mark())) {
            byTarget.computeIfAbsent(h.target(), k -> new ArrayList<>()).add(h);
        }
        List<CombatContracts.Struck> out = new ArrayList<>();
        for (Map.Entry<Integer, List<EffectLedger.Hit>> e : byTarget.entrySet()) {
            if (out.size() == MOST_STRUCK) {
                break;
            }
            List<EffectLedger.Hit> hits = e.getValue();
            EffectLedger.Died death = EffectLedger.death(e.getKey(), since.mark());
            Dropped d = of(death == null ? List.of() : death.drops());
            out.add(new CombatContracts.Struck(
                    e.getKey(),
                    hits.get(0).targetType(),
                    hits.size(),
                    (int) hits.stream().filter(EffectLedger.Hit::landed).count(),
                    hits.stream().mapToDouble(EffectLedger.Hit::dealt).sum(),
                    death != null,
                    d.drops(),
                    d.left()));
        }
        return out;
    }

    private static Dropped of(List<Integer> drops) {
        List<Integer> kept = drops.size() > MOST_DROPS ? List.copyOf(drops.subList(0, MOST_DROPS)) : List.copyOf(drops);
        return new Dropped(kept, EffectLedger.left(kept));
    }
}
