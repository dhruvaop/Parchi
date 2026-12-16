package com.parchiflow.parchi;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** The matrix is {@link ParchiService#canTransition}, the same rules the lock paths enforce. */
class ParchiStatusMachineTest {
    static final List<String> STATUSES = List.of("DRAFT", "ESTIMATED", "WEIGHING", "FINALIZED", "CANCELLED");
    private static final Set<String> OPEN = Set.of("DRAFT", "ESTIMATED", "WEIGHING");

    @Test
    void transitions() {
        for (String from : STATUSES) {
            for (String to : STATUSES) {
                boolean allowed = ParchiService.canTransition(from, to);
                if (from.equals(to) || !OPEN.contains(from)) assertThat(allowed).as(from + "->" + to).isFalse();
                if (to.equals("DRAFT") && !from.equals("DRAFT")) assertThat(allowed).isFalse();
                if (!from.equals(to) && OPEN.contains(from) && (to.equals("WEIGHING") || to.equals("FINALIZED") || to.equals("CANCELLED"))) {
                    assertThat(allowed).as(from + "->" + to).isTrue();
                }
                if (from.equals("DRAFT") && to.equals("ESTIMATED")) assertThat(allowed).isTrue();
                if (from.equals("WEIGHING") && to.equals("ESTIMATED")) assertThat(allowed).isFalse();
            }
        }
    }

    @Test
    void settledIsInvalid() {
        assertThat(STATUSES).doesNotContain("SETTLED", "PAID");
        assertThat(ParchiService.canTransition("ESTIMATED", "SETTLED")).isFalse();
        assertThat(ParchiService.canTransition("SETTLED", "FINALIZED")).isFalse();
        assertThat(ParchiService.canTransition("FINALIZED", "WEIGHING")).isFalse();
    }
}
