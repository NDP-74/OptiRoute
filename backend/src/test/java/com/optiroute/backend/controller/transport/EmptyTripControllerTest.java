package com.optiroute.backend.controller.transport;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

import com.optiroute.backend.entity.transport.EmptyTripLink;
import com.optiroute.backend.repository.transport.EmptyTripLinkRepository;
import com.optiroute.backend.service.transport.EmptyTripService;
import com.optiroute.backend.controller.transport.EmptyTripController.LinkSort;
import com.optiroute.backend.controller.transport.EmptyTripController.LinkStatus;

class EmptyTripControllerTest {
    private final EmptyTripLinkRepository links = mock(EmptyTripLinkRepository.class);
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final EmptyTripController controller = new EmptyTripController(links, jdbc, mock(EmptyTripService.class));

    @Test
    void exposesTheLinkedRoutesIndependentRetriesAndBothKindsOfAnomalies() {
        var link = new EmptyTripLink();
        link.setId(9007199254740993L);
        link.setPreviousRouteId(1L); link.setNextRouteId(2L); link.setGeneratedServiceId(3L);
        link.setStatus("PENDING"); link.setAttempts(2);
        link.setWarning("Retard"); link.setLastError("GPS indisponible");
        when(links.findAll(any(Pageable.class))).thenReturn(new PageImpl<>(List.of(link), PageRequest.of(0, 20), 21));
        when(jdbc.queryForObject("select last_error from empty_trip_refresh where id = 1", String.class))
            .thenReturn("Réconciliation à retenter");

        var result = controller.list(0, null, LinkSort.ID_DESC);

        assertTrue(result.hasNext());
        var response = result.links().getFirst();
        assertEquals("9007199254740993", response.id());
        assertEquals(1L, response.previousRouteId());
        assertEquals(2L, response.nextRouteId());
        assertEquals(3L, response.generatedServiceId());
        assertEquals("PENDING", response.status());
        assertEquals(2, response.attempts());
        assertEquals(link.getNextAttempt(), response.nextAttempt());
        assertEquals("Retard", response.warning());
        assertEquals("GPS indisponible", response.lastError());
        assertEquals("Réconciliation à retenter", result.refreshError());
    }

    @Test
    void rejectsNegativePageWithoutQueryingTheDatabase() {
        var error = assertThrows(ResponseStatusException.class, () -> controller.list(-1, null, LinkSort.ID_DESC));
        assertEquals(HttpStatus.BAD_REQUEST, error.getStatusCode());
        verifyNoInteractions(links, jdbc);
    }

    @Test
    void filtersAndSortsBeforePaginating() {
        when(links.findByStatus(eq("FAILED"), any(Pageable.class)))
            .thenReturn(new PageImpl<>(List.of(), PageRequest.of(1, 20), 21));

        var result = controller.list(1, LinkStatus.FAILED, LinkSort.ROUTES);

        var pageable = org.mockito.ArgumentCaptor.forClass(Pageable.class);
        verify(links).findByStatus(eq("FAILED"), pageable.capture());
        assertEquals(1, pageable.getValue().getPageNumber());
        assertEquals(20, pageable.getValue().getPageSize());
        assertEquals(Sort.Direction.ASC, pageable.getValue().getSort().getOrderFor("previousRouteId").getDirection());
        assertEquals(Sort.Direction.ASC, pageable.getValue().getSort().getOrderFor("nextRouteId").getDirection());
        assertFalse(result.hasNext());
        verify(links, never()).findAll(any(Pageable.class));
    }

    @Test
    void supportsSortingByStatusAndByOldestLinkWithoutFiltering() {
        when(links.findAll(any(Pageable.class))).thenReturn(new PageImpl<>(List.of()));
        controller.list(0, null, LinkSort.STATUS);
        controller.list(0, null, LinkSort.ID_ASC);
        var pageable = org.mockito.ArgumentCaptor.forClass(Pageable.class);
        verify(links, times(2)).findAll(pageable.capture());
        assertEquals(Sort.Direction.ASC, pageable.getAllValues().getFirst().getSort().getOrderFor("status").getDirection());
        assertEquals(Sort.Direction.ASC, pageable.getAllValues().getLast().getSort().getOrderFor("id").getDirection());
    }
}
