package com.optiroute.backend.dto.response.cost;

import java.math.BigDecimal;

import com.optiroute.backend.utils.MoneyUtils;
import com.fasterxml.jackson.annotation.JsonIgnore;

public record AppliedCostResponse(String label, BigDecimal amount, @JsonIgnore Long costParameterId) {

    public AppliedCostResponse(String label, BigDecimal amount) {
        this(label, amount, null);
    }

    public AppliedCostResponse {
        amount = MoneyUtils.round(amount);
    }
}
