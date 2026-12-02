package com.optiroute.backend.entity.transport;

import java.time.OffsetDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

@Entity
@Table(name = "dashdoc_webhook_event")
@Getter
@Setter
public class DashdocWebhookEvent {
    @Id
    private Long id;

    @Column(nullable = false)
    private String transportUid;

    @Column(nullable = false)
    private OffsetDateTime eventCreated;

    @Column(nullable = false, columnDefinition = "text")
    private String payload;

    @Column(nullable = false)
    private String status;

    @Column(nullable = false)
    private int attempts;

    @Column(nullable = false)
    private OffsetDateTime nextAttempt;

    @Column(columnDefinition = "text")
    private String lastError;
}
