package com.optiroute.backend.repository.absence;

import static org.junit.jupiter.api.Assertions.*;

import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import com.optiroute.backend.dto.absence.AbsenceDtos.DecisionInput;
import com.optiroute.backend.service.absence.AbsenceAdminService;
import com.optiroute.backend.type.absence.AbsenceDecision;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@EnabledIfEnvironmentVariable(named = "ABSENCE_TEST_URL",
    matches = "jdbc:postgresql://127\\.0\\.0\\.1:[0-9]+/absence_test")
@DataJpaTest(properties = {
    "spring.datasource.url=${ABSENCE_TEST_URL}",
    "spring.datasource.username=${ABSENCE_TEST_USER:}",
    "spring.datasource.password=${ABSENCE_TEST_PASSWORD:}",
    "spring.jpa.hibernate.ddl-auto=none",
    "spring.sql.init.mode=never"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(AbsenceAdminService.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class AbsenceDecisionConcurrencyPostgresTest {
    @Autowired private JdbcTemplate jdbc;
    @Autowired private AbsenceAdminService service;

    @Test
    void simultaneousDecisionsForSameRequestDebitOnlyOnce() throws Exception {
        runRace(true);
    }

    @Test
    void simultaneousDecisionsForSameBalanceRequireFreshPreview() throws Exception {
        runRace(false);
    }

    private void runRace(boolean sameRequest) throws Exception {
        String suffix = UUID.randomUUID().toString();
        String operator = "op-" + suffix;
        Long operatorId = null, userId = null, driverId = null, typeId = null, accountId = null, firstId = null, secondId = null;
        try {
            operatorId = id("insert into users (login, role, created_at) values (?, 'OPERATOR', now()) returning id", operator);
            userId = id("insert into users (login, role, created_at) values (?, 'DRIVER', now()) returning id", "driver-" + suffix);
            driverId = id("""
                insert into driver (user_id, first_name, last_name, is_active, cost_type, driver_type, created_at, updated_at)
                values (?, 'A', 'B', true, 'HOURLY', 'REGIONAL', now(), now()) returning id
                """, userId);
            typeId = id("""
                insert into absence_type (name, active, balance_kind, created_at, updated_at)
                values (?, true, 'CP', now(), now()) returning id
                """, "type-" + suffix);
            accountId = id("""
                insert into leave_account (driver_id, kind, period_start, period_end, balance, version, created_at, updated_at)
                values (?, 'CP', '2027-01-01', '2027-12-31', 5.00, 0, now(), now()) returning id
                """, driverId);
            firstId = request(driverId, typeId, "2027-01-04");
            secondId = request(driverId, typeId, "2027-01-05");
            long first = firstId, second = sameRequest ? firstId : secondId, account = accountId;
            var ready = new CountDownLatch(2);
            var start = new CountDownLatch(1);
            try (var pool = Executors.newFixedThreadPool(2)) {
                var one = pool.submit(() -> decide(first, account, operator, ready, start));
                var two = pool.submit(() -> decide(second, account, operator, ready, start));
                assertTrue(ready.await(10, TimeUnit.SECONDS));
                start.countDown();
                boolean firstResult = one.get(20, TimeUnit.SECONDS);
                boolean secondResult = two.get(20, TimeUnit.SECONDS);
                assertNotEquals(firstResult, secondResult);
            }
            assertEquals(0, new java.math.BigDecimal("4.00").compareTo(
                jdbc.queryForObject("select balance from leave_account where id = ?", java.math.BigDecimal.class, accountId)));
            assertEquals(1, jdbc.queryForObject(
                "select count(*) from absence_request where id in (?, ?) and status = 'APPROVED' and debited_days = 1",
                Integer.class, firstId, secondId));
        } finally {
            if (firstId != null) jdbc.update("delete from absence_request where id = ?", firstId);
            if (secondId != null) jdbc.update("delete from absence_request where id = ?", secondId);
            if (accountId != null) jdbc.update("delete from leave_account where id = ?", accountId);
            if (typeId != null) jdbc.update("delete from absence_type where id = ?", typeId);
            if (driverId != null) jdbc.update("delete from driver where id = ?", driverId);
            if (userId != null) jdbc.update("delete from users where id = ?", userId);
            if (operatorId != null) jdbc.update("delete from users where id = ?", operatorId);
        }
    }

    private boolean decide(long id, long account, String operator, CountDownLatch ready, CountDownLatch start) throws InterruptedException {
        ready.countDown();
        if (!start.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("Start timed out");
        try {
            service.decide(id, operator, new DecisionInput(AbsenceDecision.APPROVED, null, account, 0L));
            return true;
        } catch (ResponseStatusException exception) {
            assertEquals(409, exception.getStatusCode().value());
            return false;
        }
    }

    private Long request(Long driver, Long type, String date) {
        return id("""
            insert into absence_request (driver_id, absence_type_id, start_date, end_date, start_part, end_part, status, created_at, updated_at)
            values (?, ?, cast(? as date), cast(? as date), 'MORNING', 'AFTERNOON', 'PENDING', now(), now()) returning id
            """, driver, type, date, date);
    }

    private Long id(String sql, Object... args) {
        return jdbc.queryForObject(sql, Long.class, args);
    }
}
