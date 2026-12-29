package com.optiroute.backend.controller.fee;

import java.util.List;

import com.optiroute.backend.dto.fee.DriverFeeDtos.Fee;
import com.optiroute.backend.service.fee.DriverFeeService;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/fees")
public class FeeAdminController {
    private final DriverFeeService service;

    public FeeAdminController(DriverFeeService service) { this.service = service; }

    @GetMapping
    public List<Fee> month(@RequestParam Long driverId, @RequestParam String month) {
        return service.month(driverId, DriverFeeController.parseMonth(month));
    }
}
