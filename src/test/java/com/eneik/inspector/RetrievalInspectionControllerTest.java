package com.eneik.inspector;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.eneik.factory.retrieval.RetrievalRunNotFoundException;
import com.eneik.factory.retrieval.RetrievalRunSummary;
import com.eneik.factory.retrieval.RetrievalSelection;
import com.eneik.factory.retrieval.RetrievalTelemetryRepository;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class RetrievalInspectionControllerTest {

    private final RetrievalTelemetryRepository repository = mock(RetrievalTelemetryRepository.class);
    private final RetrievalInspectionController controller =
            new RetrievalInspectionController(repository);

    @Test
    void returnsRankedSlotsWithWeightsAndTieBreak() {
        when(repository.findTieBreakByRunId(7L)).thenReturn("effective_weight DESC, slot_id ASC");
        when(repository.findSelectionsByRunId(7L)).thenReturn(List.of(
                RetrievalSelection.selected("SLOT-03", 8.0d),
                RetrievalSelection.selected("SLOT-01", 5.0d)));

        RetrievalInspectionController.RunInspectionResponse response = controller.run(7L);

        assertThat(response.runId()).isEqualTo(7L);
        assertThat(response.tieBreak()).isEqualTo("effective_weight DESC, slot_id ASC");
        assertThat(response.slots()).hasSize(2);
        assertThat(response.slots().get(0).slotId()).isEqualTo("SLOT-03");
        assertThat(response.slots().get(0).effectiveWeight()).isEqualTo(8.0d);
    }

    @Test
    void unknownRunPropagatesNotFound() {
        when(repository.findTieBreakByRunId(404L)).thenThrow(new RetrievalRunNotFoundException(404L));

        assertThatThrownBy(() -> controller.run(404L))
                .isInstanceOf(RetrievalRunNotFoundException.class);
    }

    @Test
    void historyIsBoundedByLimit() {
        when(repository.findRecentRuns(5)).thenReturn(List.of(
                new RetrievalRunSummary(2L, "run-b", "COMPLETED", "slot_id ASC", Instant.EPOCH)));

        RetrievalInspectionController.HistoryResponse response = controller.history(5);

        assertThat(response.runs()).hasSize(1);
        verify(repository).findRecentRuns(5);
    }

    @Test
    void historyLimitIsClampedToAtLeastOne() {
        when(repository.findRecentRuns(1)).thenReturn(List.of());

        controller.history(0);

        verify(repository).findRecentRuns(1);
    }
}
