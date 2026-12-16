package com.parchiflow.parchi;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Forward edges and cancellation only. SETTLED is not a status. Same-state edits are allowed; a same-state "set status" is not. */
class ParchiStatusMachineTest {
    static final List<String> STATUSES = List.of("DRAFT", "ESTIMATED", "WEIGHING", "FINALIZED", "CANCELLED");
    private static final Set<String> OPEN = Set.of("DRAFT", "ESTIMATED", "WEIGHING");

    static boolean canTransition(String from, String to) {
        if (from.equals(to)) return false;
        if (!STATUSES.contains(from) || !STATUSES.contains(to)) return false;
        if (!OPEN.contains(from)) return false;
        return switch (to) {
            case "WEIGHING", "FINALIZED", "CANCELLED" -> true;
            case "ESTIMATED" -> from.equals("DRAFT");
            default -> false;
        };
    }

    @Test
    void transitions() {
        for (String from : STATUSES) {
            for (String to : STATUSES) {
                boolean allowed = canTransition(from, to);
                if (from.equals(to) || !OPEN.contains(from)) assertThat(allowed).as(from + "->" + to).isFalse();
                if (to.equals("DRAFT") && !from.equals("DRAFT")) assertThat(allowed).isFalse();
                if (!from.equals(to) && OPEN.contains(from) && (to.equals("WEIGHING") || to.equals("FINALIZED") || to.equals("CANCELLED"))) {
                    assertThat(allowed).as(from + "->" + to).isTrue();
                }
            }
        }
    }

    @Test
    void settledIsInvalid() {
        assertThat(STATUSES).doesNotContain("SETTLED", "PAID");
        assertThat(canTransition("ESTIMATED", "SETTLED")).isFalse();
        assertThat(canTransition("SETTLED", "FINALIZED")).isFalse();
    }
}
