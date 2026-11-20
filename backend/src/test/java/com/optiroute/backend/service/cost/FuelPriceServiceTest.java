package com.optiroute.backend.service.cost;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

class FuelPriceServiceTest {

    private static final String PRICE_URL =
        "https://data.economie.gouv.fr/api/explore/v2.1/catalog/datasets/prix-des-carburants-en-france-flux-instantane-v2/records?limit=100";

    @Test
    void shouldReturnAverageDieselPriceExcludingVat() {
        RestTemplate restTemplate = new RestTemplate();
        MockRestServiceServer server = MockRestServiceServer.createServer(restTemplate);
        server.expect(requestTo(PRICE_URL))
            .andRespond(withSuccess("""
                {"results":[{"gazole_prix":1.8},{"gazole_prix":2.4}]}
                """, MediaType.APPLICATION_JSON));

        FuelPriceService service = new FuelPriceService(restTemplate);

        assertEquals(1.75, service.getAverageDieselPrice(), 0.0001);
        server.verify();
    }

    @Test
    void shouldUseFallbackDieselPriceExcludingVatWhenNoPriceIsAvailable() {
        RestTemplate restTemplate = new RestTemplate();
        MockRestServiceServer server = MockRestServiceServer.createServer(restTemplate);
        server.expect(requestTo(PRICE_URL))
            .andRespond(withSuccess("{\"results\":[]}", MediaType.APPLICATION_JSON));

        FuelPriceService service = new FuelPriceService(restTemplate);

        assertEquals(1.5, service.getAverageDieselPrice(), 0.0001);
        server.verify();
    }
}
