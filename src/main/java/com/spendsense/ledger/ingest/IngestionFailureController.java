package com.spendsense.ledger.ingest;

import com.spendsense.ledger.common.NotFoundException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;

/** For admins only. */
@RestController
@RequestMapping("/api/admin/ingestion-failures")
public class IngestionFailureController {

    record FailureResponse(Long id, FailureReason reason, String detail, String mailboxId, String payload,
                           String topic, int partition, long offset, Instant createdAt) {
        static FailureResponse from(IngestionFailure failure) {
            return new FailureResponse(failure.getId(), failure.getReason(), failure.getDetail(),
                    failure.getMailboxId(), failure.getPayload(), failure.getTopic(), failure.getPartitionNo(),
                    failure.getRecordOffset(), failure.getCreatedAt());
        }
    }

    private final IngestionFailureRepository failures;
    private final EventImporter importer;

    public IngestionFailureController(IngestionFailureRepository failures, EventImporter importer) {
        this.failures = failures;
        this.importer = importer;
    }

    @GetMapping
    Page<FailureResponse> list(Pageable page) {
        return failures.findAll(PageRequest.of(page.getPageNumber(), page.getPageSize(),
                Sort.by("id").descending())).map(FailureResponse::from);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void dismiss(@PathVariable Long id) {
        failures.delete(failures.findById(id).orElseThrow(NotFoundException::new));
    }

    @PostMapping("/{id}/retry")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void retry(@PathVariable Long id) {
        importer.retry(id);
    }
}
