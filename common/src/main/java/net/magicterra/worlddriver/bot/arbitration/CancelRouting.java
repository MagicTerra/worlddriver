package net.magicterra.worlddriver.bot.arbitration;

import java.util.ArrayList;
import java.util.List;

/**
 * Pure routing for a targeted {@code mc.bot.cancel{process:<name>}} (gap#72-②). Decides WHAT a named cancel hits — the
 * user-task slot by kind, a chain's internal episode by NAME — and shapes the honest result. Server-safe and
 * side-effect free so the routing semantics are matrix-testable; {@code BotBrain.cancel} executes the plan (the user
 * task's cancel / {@link Chain#cancelEpisode}) on the bot's tick thread.
 */
public final class CancelRouting {

    /**
     * Resolved targets of one named cancel. {@code cancelUserProcess} = the user-task slot's process matched by kind;
     * {@code episodeTargets} = chains whose episode must be cancelled via {@link Chain#cancelEpisode}; {@code labels} =
     * distinguishable descriptions of every hit, in routing order, for the honest {@code cancelled} result field.
     */
    public record Plan(boolean cancelUserProcess, List<Chain> episodeTargets, List<String> labels) {}

    private CancelRouting() {}

    /**
     * Resolve a named cancel ({@code which} is never "all" — the caller handles that broadcast separately) against the
     * user slot and the registered chains.
     *
     * <p>The steps, in order, both taken when both match:
     *
     * <ol>
     *   <li><b>user slot by kind</b> — the user-verb process (P1-⑦ semantics), labelled {@code user/<kind>-process};
     *   <li><b>chain episode by NAME</b> — only a LIVE episode ({@link Chain#episodePhase} non-null) counts as a hit,
     *       labelled {@code <name>-episode}. An idle chain's {@code cancelEpisode} is a documented no-op, so "hit"
     *       would be a lie (the gap#72-② live incident: byName("bunker") found an idle chain of that name and cancel
     *       said ok:true while nothing stopped).
     * </ol>
     */
    public static Plan resolve(String which, String userProcessKind, List<Chain> chains) {
        List<Chain> targets = new ArrayList<>();
        List<String> labels = new ArrayList<>();
        boolean user = userProcessKind != null && userProcessKind.equals(which);
        if (user) {
            labels.add("user/" + which + "-process");
        }
        for (Chain ch : chains) {
            if (which.equals(ch.name()) && ch.episodePhase() != null) {
                targets.add(ch);
                labels.add(ch.name() + "-episode");
                break;
            }
        }
        return new Plan(user, List.copyOf(targets), List.copyOf(labels));
    }
}
