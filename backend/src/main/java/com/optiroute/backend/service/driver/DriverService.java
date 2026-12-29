package com.optiroute.backend.service.driver;

import jakarta.persistence.EntityNotFoundException;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import com.optiroute.backend.dto.request.driver.DriverRequest;
import com.optiroute.backend.dto.response.driver.DriverResponse;
import com.optiroute.backend.dto.response.driver.DriverLightResponse;
import com.optiroute.backend.entity.driver.Driver;
import com.optiroute.backend.entity.User;
import com.optiroute.backend.repository.driver.DriverRepository;
import com.optiroute.backend.repository.fee.DriverFeeRepository;
import com.optiroute.backend.repository.UserRepository;
import com.optiroute.backend.service.vehicle.SemiTrailerService;
import com.optiroute.backend.service.vehicle.TractorService;

import com.optiroute.backend.type.UserRole;
import com.optiroute.backend.utils.DriverUtils;

import java.util.List;

@Service
public class DriverService {

    private final DriverRepository driverRepository;
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final TractorService tractorService;
    private final SemiTrailerService semiTrailerService;
    private final DriverFeeRepository fees;

    public DriverService(DriverRepository driverRepository, UserRepository userRepository, PasswordEncoder passwordEncoder,
            TractorService tractorService, SemiTrailerService semiTrailerService, DriverFeeRepository fees) {
        this.driverRepository = driverRepository;
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.tractorService = tractorService;
        this.semiTrailerService = semiTrailerService;
        this.fees = fees;
    }

    public List<DriverLightResponse> getAll() {
        return driverRepository.findAll().stream().map(driver -> DriverUtils.toSummaryResponse(driver)).toList();
    }

    @Transactional(readOnly = true)
    public DriverResponse getById(Long id) {
        Driver driver = driverRepository.findById(id).orElseThrow(() -> new EntityNotFoundException("Driver not found with id: " + id));

        return DriverUtils.toDriverResponse(driver);
    }

    public Driver getEntityById(Long id) {
        return driverRepository.findById(id).orElseThrow(() -> new EntityNotFoundException("Driver not found with id: " + id));
    }

    @Transactional
    public DriverResponse createDriver(DriverRequest request) {
        Driver driver = new Driver();
        User user = new User();
        user.setLogin(DriverUtils.generateUniqueLogin(userRepository, request.firstName(), request.lastName()));
        user.setPassword(passwordEncoder.encode(user.getLogin()));
        user.setRole(UserRole.DRIVER);
        user.setFirstName(request.firstName());
        user.setLastName(request.lastName());
        driver.setUser(userRepository.save(user));
        driver.setFirstName(request.firstName());
        driver.setLastName(request.lastName());
        driver.setAnnualSalary(request.annualSalary());
        driver.setMonthlyWorkingHours(request.monthlyWorkingHours());
        applyLocation(driver,request);
        applyVehicleAndTypes(driver,request);

        Driver savedDriver = driverRepository.save(driver);
        return DriverUtils.toDriverResponse(savedDriver);
    }

    @Transactional
    public DriverResponse updateDriver(Long id, DriverRequest request) {
        Driver driver = driverRepository.findById(id).orElseThrow(() -> new EntityNotFoundException("Driver not found with id " + id));
        User user = driver.getUser();
        if (!DriverUtils.loginMatchesName(user.getLogin(), request.firstName(), request.lastName())) {
            user.setLogin(DriverUtils.generateUniqueLogin(userRepository, request.firstName(), request.lastName(), user.getId()));
        }
        user.setFirstName(request.firstName());
        user.setLastName(request.lastName());
        driver.setFirstName(request.firstName());
        driver.setLastName(request.lastName());
        driver.setAnnualSalary(request.annualSalary());
        driver.setMonthlyWorkingHours(request.monthlyWorkingHours());
        applyLocation(driver,request);
        applyVehicleAndTypes(driver,request);

        Driver updatedDriver = driverRepository.save(driver);
        return DriverUtils.toDriverResponse(updatedDriver);
    }

    private void applyVehicleAndTypes(Driver driver, DriverRequest request) {
        driver.setTractor(request.tractorId() == null ? null : tractorService.getEntityById(request.tractorId()));
        driver.setSemiTrailer(request.semiTrailerId() == null ? null : semiTrailerService.getEntityById(request.semiTrailerId()));
        driver.setCostType(request.costType());
        driver.setDriverType(request.driverType());
    }

    private void applyLocation(Driver driver, DriverRequest request) {
        driver.setLocationLabel(request.locationLabel());
        driver.setLocationLatitude(request.locationLatitude());
        driver.setLocationLongitude(request.locationLongitude());
    }

    @Transactional
    public void deleteDriver(Long id) {
        Driver driver = driverRepository.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("Driver not found with id " + id));
        if (fees.countByDriverId(id) > 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                "Ce conducteur possède des frais déclarés ou estimés. Son historique doit être conservé.");
        }
        User user = driver.getUser();
        driverRepository.delete(driver);
        driverRepository.flush();
        userRepository.delete(user);
    }
}