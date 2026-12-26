package com.optiroute.backend.repository.absence;

import static org.junit.jupiter.api.Assertions.*;

import java.time.LocalDate;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import com.optiroute.backend.entity.User;
import com.optiroute.backend.entity.absence.AbsenceRequest;
import com.optiroute.backend.entity.absence.AbsenceType;
import com.optiroute.backend.entity.absence.LeaveAccount;
import com.optiroute.backend.entity.driver.Driver;
import com.optiroute.backend.type.UserRole;
import com.optiroute.backend.type.absence.AbsenceStatus;
import com.optiroute.backend.type.absence.DayPart;
import com.optiroute.backend.type.absence.BalanceKind;
import com.optiroute.backend.type.absence.AbsenceDecision;
import com.optiroute.backend.dto.absence.AbsenceDtos.DecisionInput;
import com.optiroute.backend.service.absence.AbsenceAdminService;
import com.optiroute.backend.type.driver.DriverCostType;
import com.optiroute.backend.type.driver.DriverType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.context.annotation.Import;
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
class AbsenceRequestRepositoryPostgresTest {
    @Autowired private AbsenceRequestRepository requests;
    @Autowired private TestEntityManager entities;
    @Autowired private AbsenceAdminService service;
    private final LocalDate day = LocalDate.of(2027, 1, 4);
    private static final List<AbsenceStatus> BLOCKING = List.of(AbsenceStatus.PENDING, AbsenceStatus.APPROVED);

    @Test
    void checksInclusiveHalfDaysAndOnlyBlockingRequestsForTheSameDriver() {
        Driver driver = driver();
        Driver otherDriver = driver();
        AbsenceType type = new AbsenceType();
        type.setName("Test " + UUID.randomUUID());
        entities.persist(type);
        AbsenceRequest request = new AbsenceRequest();
        request.setDriver(driver);
        request.setAbsenceType(type);
        request.setStartDate(day);
        request.setEndDate(day);
        request.setStartPart(DayPart.MORNING);
        request.setEndPart(DayPart.MORNING);
        request.setStatus(AbsenceStatus.PENDING);
        entities.persistAndFlush(request);

        assertTrue(overlaps(driver, day, DayPart.MORNING, day, DayPart.MORNING));
        assertTrue(overlaps(driver, day, DayPart.MORNING, day, DayPart.AFTERNOON));
        assertFalse(overlaps(driver, day, DayPart.AFTERNOON, day, DayPart.AFTERNOON));
        assertFalse(overlaps(otherDriver, day, DayPart.MORNING, day, DayPart.MORNING));

        request.setStartPart(DayPart.AFTERNOON);
        request.setEndDate(day.plusDays(1));
        request.setEndPart(DayPart.MORNING);
        request.setStatus(AbsenceStatus.APPROVED);
        entities.flush();
        assertFalse(overlaps(driver, day, DayPart.MORNING, day, DayPart.MORNING));
        assertTrue(overlaps(driver, day, DayPart.AFTERNOON, day, DayPart.AFTERNOON));
        assertTrue(overlaps(driver, day.plusDays(1), DayPart.MORNING, day.plusDays(1), DayPart.MORNING));
        assertFalse(overlaps(driver, day.plusDays(1), DayPart.AFTERNOON, day.plusDays(1), DayPart.AFTERNOON));
        assertTrue(overlaps(driver, day.minusDays(1), DayPart.MORNING, day.plusDays(2), DayPart.AFTERNOON));

        request.setStatus(AbsenceStatus.REJECTED);
        entities.flush();
        assertFalse(overlaps(driver, day, DayPart.AFTERNOON, day.plusDays(1), DayPart.MORNING));
    }

    @Test
    void decisionDebitsOnceAndRecordsAccountAndQuantity() {
        Driver driver = driver();
        AbsenceType type = new AbsenceType();
        type.setName("Test " + UUID.randomUUID());
        type.setBalanceKind(BalanceKind.CP);
        entities.persist(type);
        User operator = new User();
        operator.setLogin("operator-" + UUID.randomUUID());
        operator.setRole(UserRole.OPERATOR);
        entities.persist(operator);
        LeaveAccount account = new LeaveAccount();
        account.setDriver(driver);
        account.setKind(BalanceKind.CP);
        account.setPeriodStart(day.minusMonths(1));
        account.setPeriodEnd(day.plusMonths(11));
        account.setBalance(new BigDecimal("5.00"));
        entities.persistAndFlush(account);
        AbsenceRequest request = new AbsenceRequest();
        request.setDriver(driver);
        request.setAbsenceType(type);
        request.setStartDate(day);
        request.setEndDate(day);
        entities.persistAndFlush(request);
        DecisionInput input = new DecisionInput(AbsenceDecision.APPROVED, null, account.getId(), account.getVersion());
        var decision = service.decide(request.getId(), operator.getLogin(), input);
        assertEquals(0, BigDecimal.ONE.compareTo(decision.debitedDays()));
        entities.clear();
        AbsenceRequest saved = requests.findById(request.getId()).orElseThrow();
        assertEquals(AbsenceStatus.APPROVED, saved.getStatus());
        assertEquals(operator.getId(), saved.getDecidedBy().getId());
        assertEquals(account.getId(), saved.getDebitedAccount().getId());
        assertEquals(0, BigDecimal.ONE.compareTo(saved.getDebitedDays()));
        assertEquals(0, new BigDecimal("4.00").compareTo(saved.getDebitedAccount().getBalance()));
        assertThrows(ResponseStatusException.class, () -> service.decide(request.getId(), operator.getLogin(), input));
    }

    private boolean overlaps(Driver driver, LocalDate start, DayPart startPart, LocalDate end, DayPart endPart) {
        return requests.overlaps(driver.getId(), BLOCKING, start, startPart, end, endPart,
            DayPart.MORNING, DayPart.AFTERNOON);
    }

    private Driver driver() {
        User user = new User();
        user.setLogin("test-" + UUID.randomUUID());
        user.setRole(UserRole.DRIVER);
        entities.persist(user);
        Driver driver = new Driver();
        driver.setUser(user);
        driver.setFirstName("Test");
        driver.setLastName("Conducteur");
        driver.setCostType(DriverCostType.HOURLY);
        driver.setDriverType(DriverType.REGIONAL);
        return entities.persistAndFlush(driver);
    }
}
