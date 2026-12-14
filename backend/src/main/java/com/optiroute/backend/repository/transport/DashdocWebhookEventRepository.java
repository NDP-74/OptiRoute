package com.optiroute.backend.repository.transport;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import java.util.Optional;

import com.optiroute.backend.entity.transport.DashdocWebhookEvent;

public interface DashdocWebhookEventRepository
        extends JpaRepository<DashdocWebhookEvent, Long>, JpaSpecificationExecutor<DashdocWebhookEvent> {
    Optional<DashdocWebhookEvent> findFirstByTransportUidAndStatusOrderByEventCreatedDescIdDesc(String transportUid, String status);
}
