package com.optiroute.backend.repository.transport;

import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.jpa.repository.JpaRepository;

import com.optiroute.backend.entity.transport.DashdocWebhookEvent;

public interface DashdocWebhookEventRepository extends JpaRepository<DashdocWebhookEvent, Long> {
    Slice<DashdocWebhookEvent> findAllByOrderByEventCreatedDescIdDesc(Pageable pageable);
}
