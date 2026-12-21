package com.optiroute.backend.service.vehicle;

import com.optiroute.backend.exception.ResourceInUseException;
import com.optiroute.backend.repository.EventRepository;
import java.util.List;

import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.optiroute.backend.dto.request.vehicle.SemiTrailerRequest;
import com.optiroute.backend.dto.request.vehicle.TrailerTypeRequest;
import com.optiroute.backend.dto.response.vehicle.SemiTrailerResponse;
import com.optiroute.backend.dto.response.vehicle.SemiTrailerLightResponse;
import com.optiroute.backend.dto.response.vehicle.TrailerTypeResponse;
import com.optiroute.backend.entity.vehicle.SemiTrailer;
import com.optiroute.backend.entity.vehicle.TrailerType;
import com.optiroute.backend.repository.vehicle.SemiTrailerRepository;
import com.optiroute.backend.repository.vehicle.TrailerTypeRepository;
import com.optiroute.backend.utils.VehicleUtils;

import jakarta.persistence.EntityNotFoundException;

@Service
public class SemiTrailerService {

    private final SemiTrailerRepository semiTrailerRepository;
    private final TrailerTypeRepository trailerTypeRepository;
    private final EventRepository eventRepository;

    public SemiTrailerService(SemiTrailerRepository semiTrailerRepository, TrailerTypeRepository trailerTypeRepository, EventRepository eventRepository) {
        this.eventRepository = eventRepository;
        this.semiTrailerRepository = semiTrailerRepository;
        this.trailerTypeRepository = trailerTypeRepository;
    }

    public List<SemiTrailerLightResponse> getAll() {
        return semiTrailerRepository.findAll().stream().map(semiTrailer -> VehicleUtils.toSemiTrailerLightResponse(semiTrailer)).toList();
    }

    @Transactional(readOnly = true)
    public List<TrailerTypeResponse> getAllTrailerTypes() {
        return trailerTypeRepository.findAll(Sort.by("label")).stream().map(type -> toTrailerTypeResponse(type)).toList();
    }

    @Transactional(readOnly = true)
    public TrailerTypeResponse getTrailerType(Long id) {
        return toTrailerTypeResponse(trailerTypeRepository.findById(id).orElseThrow(() -> new EntityNotFoundException("TrailerType not found with id " + id)));
    }

    @Transactional
    public TrailerTypeResponse createTrailerType(TrailerTypeRequest request) {
        String label = validateTrailerTypeLabel(request.label());
        if (trailerTypeRepository.findByLabelIgnoreCase(label).isPresent()) {
            throw new IllegalArgumentException("A trailer type with this label already exists");
        }

        TrailerType trailerType = new TrailerType();
        trailerType.setLabel(label);
        trailerType.setLoadingDuration(request.loadingDuration());
        trailerType.setUnloadingDuration(request.unloadingDuration());
        return toTrailerTypeResponse(trailerTypeRepository.save(trailerType));
    }

    @Transactional
    public TrailerTypeResponse updateTrailerType(Long id, TrailerTypeRequest request) {
        String label = validateTrailerTypeLabel(request.label());
        TrailerType trailerType = trailerTypeRepository.findById(id).orElseThrow(() -> new EntityNotFoundException("TrailerType not found with id " + id));

        trailerTypeRepository.findByLabelIgnoreCase(label).filter(existing -> !existing.getId().equals(id)).ifPresent(existing -> {
            throw new IllegalArgumentException("A trailer type with this label already exists");
        });

        trailerType.setLabel(label);
        trailerType.setLoadingDuration(request.loadingDuration());
        trailerType.setUnloadingDuration(request.unloadingDuration());
        return toTrailerTypeResponse(trailerTypeRepository.save(trailerType));
    }

    @Transactional(readOnly = true)
    public SemiTrailerResponse getById(Long id) {
        SemiTrailer semiTrailer = semiTrailerRepository.findById(id).orElseThrow(() -> new EntityNotFoundException("SemiTrailer not found with id: " + id));

        return VehicleUtils.toSemiTrailerResponse(semiTrailer);
    }

    public SemiTrailer getEntityById(Long id) {
        return semiTrailerRepository.findById(id).orElseThrow(() -> new EntityNotFoundException("SemiTrailer not found with id: " + id));
    }

    @Transactional
    public SemiTrailerResponse create(SemiTrailerRequest request) {

        if (semiTrailerRepository.existsByRegistration(request.registration())) {
            throw new IllegalArgumentException("A semiTrailer with registration " + request.registration() + " already exists");
        }

        SemiTrailer semiTrailer = new SemiTrailer();
        semiTrailer.setRegistration(request.registration());
        semiTrailer.setTrailerType(resolveTrailerType(request.trailerType()));
        semiTrailer.setPurchaseCost(request.purchaseCost());
        semiTrailer.setDepreciationStartDate(request.depreciationStartDate());
        semiTrailer.setDepreciationEndDate(request.depreciationEndDate());
        semiTrailer.setMaintenanceCostPerKm(request.maintenanceCostPerKm());

        SemiTrailer savedSemiTrailer = semiTrailerRepository.save(semiTrailer);
        return VehicleUtils.toSemiTrailerResponse(savedSemiTrailer);
    }

    @Transactional
    public SemiTrailerResponse updateSemiTrailer(Long id, SemiTrailerRequest request) {
        SemiTrailer semiTrailer = semiTrailerRepository.findById(id).orElseThrow(() -> new EntityNotFoundException("SemiTrailer not found with id " + id));

        semiTrailer.setRegistration(request.registration());
        semiTrailer.setTrailerType(resolveTrailerType(request.trailerType()));

        semiTrailer.setPurchaseCost(request.purchaseCost());
        semiTrailer.setDepreciationStartDate(request.depreciationStartDate());
        semiTrailer.setDepreciationEndDate(request.depreciationEndDate());
        semiTrailer.setMaintenanceCostPerKm(request.maintenanceCostPerKm());

        SemiTrailer updatedSemiTrailer = semiTrailerRepository.save(semiTrailer);
        return VehicleUtils.toSemiTrailerResponse(updatedSemiTrailer);
    }

    @Transactional
    public void deleteSemiTrailer(Long id) {
        if (!semiTrailerRepository.existsById(id)) {
            throw new EntityNotFoundException("SemiTrailer not found with id " + id);
        }
        ResourceInUseException.ensureUnused("cette semi-remorque", eventRepository.countBySemiTrailerId(id));

        semiTrailerRepository.deleteById(id);
    }

    @Transactional
    public void deleteTrailerType(Long id) {
        if (!trailerTypeRepository.existsById(id)) {
            throw new EntityNotFoundException("TrailerType not found with id " + id);
        }

        if (semiTrailerRepository.existsByTrailerTypeId(id)) {
            throw new IllegalArgumentException("Ce type est utilisé par au moins une semi-remorque et ne peut pas être supprimé");
        }

        trailerTypeRepository.deleteById(id);
    }

    private TrailerTypeResponse toTrailerTypeResponse(TrailerType trailerType) {
        return new TrailerTypeResponse(trailerType.getId(), trailerType.getLabel(),
            trailerType.getLoadingDuration(), trailerType.getUnloadingDuration());
    }

    private String validateTrailerTypeLabel(String label) {
        if (label == null || label.isBlank()) {
            throw new IllegalArgumentException("Trailer type label is required");
        }
        return label.trim();
    }

    private TrailerType resolveTrailerType(String requestedLabel) {
        if (requestedLabel == null || requestedLabel.isBlank()) {
            return null;
        }

        return trailerTypeRepository.findByLabelIgnoreCase(requestedLabel).orElseGet(() -> {
            TrailerType trailerType = new TrailerType();
            trailerType.setLabel(requestedLabel);
            return trailerTypeRepository.save(trailerType);
        });
    }

}