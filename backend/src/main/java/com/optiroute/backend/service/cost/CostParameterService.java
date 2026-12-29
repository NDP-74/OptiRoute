package com.optiroute.backend.service.cost;

import com.optiroute.backend.exception.ResourceInUseException;
import com.optiroute.backend.repository.EventRepository;
import com.optiroute.backend.repository.fee.DriverFeeRepository;
import jakarta.persistence.EntityNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import com.optiroute.backend.entity.cost.CostParameter;
import com.optiroute.backend.repository.cost.CostParameterRepository;

import com.optiroute.backend.entity.cost.CostCondition;
import com.optiroute.backend.repository.cost.CostConditionRepository;
import com.optiroute.backend.dto.response.cost.CostParameterResponse;
import com.optiroute.backend.dto.response.cost.CostParameterLightResponse;
import com.optiroute.backend.dto.response.cost.CostConditionResponse;
import com.optiroute.backend.dto.request.cost.CreateCostParameterRequest;
import com.optiroute.backend.dto.request.cost.UpdateCostParameterRequest;
import com.optiroute.backend.dto.request.cost.CostConditionRequest;
import com.optiroute.backend.type.cost.CostParameterAssignmentType;

import java.util.List;

@Service
@Transactional
public class CostParameterService {

    private final CostParameterRepository costParameterRepository;
    private final CostConditionRepository costConditionRepository;
    private final EventRepository eventRepository;
    private final DriverFeeRepository fees;

    public CostParameterService(CostParameterRepository costParameterRepository, CostConditionRepository costConditionRepository,
        EventRepository eventRepository, DriverFeeRepository fees) {
        this.eventRepository = eventRepository;
        this.fees = fees;
        this.costParameterRepository = costParameterRepository;
        this.costConditionRepository = costConditionRepository;
    }

    public CostParameterResponse create(CreateCostParameterRequest request) {
        CostParameter parameter = new CostParameter();

        parameter.setCategory(request.category());
        parameter.setLabel(request.label());
        parameter.setValue(request.value());
        parameter.setUnit(request.unit());
        parameter.setActive(request.isActive());
        parameter.setRequiresDriverConfirmation(Boolean.TRUE.equals(request.requiresDriverConfirmation()));
        if (request.assignmentType() != null) {
            parameter.setAssignmentType(request.assignmentType());
        }

        parameter = costParameterRepository.save(parameter);

        replaceConditions(parameter, request.conditions());

        return getById(parameter.getId());
    }

    public CostParameterResponse update(Long id, UpdateCostParameterRequest request) {

        CostParameter parameter = costParameterRepository.findById(id).orElseThrow(() -> new EntityNotFoundException("Cost parameter not found"));

        parameter.setCategory(request.category());
        parameter.setLabel(request.label());
        parameter.setValue(request.value());
        parameter.setUnit(request.unit());
        parameter.setActive(request.isActive());
        if (request.requiresDriverConfirmation() != null) {
            parameter.setRequiresDriverConfirmation(request.requiresDriverConfirmation());
        }
        if (request.assignmentType() != null) {
            parameter.setAssignmentType(request.assignmentType());
        }

        costParameterRepository.save(parameter);

        replaceConditions(parameter, request.conditions());

        return getById(id);
    }

    @Transactional(readOnly = true)
    public CostParameterResponse getById(Long id) {

        CostParameter parameter = costParameterRepository.findById(id).orElseThrow(() -> new EntityNotFoundException("Cost parameter not found"));

        return toResponse(parameter);
    }

    @Transactional(readOnly = true)
    public List<CostParameterLightResponse> getAll() {

        return costParameterRepository.findAll().stream().map(parameter -> new CostParameterLightResponse(parameter.getId(), parameter.getLabel(), parameter.getValue(),
            parameter.getUnit(), parameter.getCategory(), parameter.isActive(), parameter.getAssignmentType())).toList();
    }

    public void delete(Long id) {

        CostParameter parameter = costParameterRepository.findById(id).orElseThrow(() -> new EntityNotFoundException("Cost parameter not found"));

        ResourceInUseException.ensureUnused("ce paramètre de coût", eventRepository.countByCostParameterId(id));
        if (fees.countByCostParameterId(id) > 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                "Ce coût est utilisé par des frais conducteurs. Désactivez-le pour conserver l'historique.");
        }

        costConditionRepository.deleteByCostParameterId(parameter.getId());

        costParameterRepository.delete(parameter);
    }

    public CostParameterResponse setActive(Long id, boolean active) {

        CostParameter parameter = costParameterRepository.findById(id).orElseThrow(() -> new EntityNotFoundException("Cost parameter not found"));

        parameter.setActive(active);

        costParameterRepository.save(parameter);

        return toResponse(parameter);
    }

    private void replaceConditions(CostParameter parameter, List<CostConditionRequest> requests) {
        boolean usesConditions = parameter.getAssignmentType() != CostParameterAssignmentType.MANUAL
            && parameter.getAssignmentType() != CostParameterAssignmentType.ALWAYS && requests != null;
        if (usesConditions) {
            // Validation avant toute écriture : une condition invalide ferait échouer tous les calculs de coûts
            requests.forEach(CostConditionService::validate);
        }

        costConditionRepository.deleteByCostParameterId(parameter.getId());
        if (!usesConditions) {
            return;
        }

        for (CostConditionRequest conditionRequest : requests) {
            CostCondition condition = new CostCondition();

            condition.setCostParameter(parameter);
            condition.setSource(conditionRequest.source());
            condition.setField(conditionRequest.field());
            condition.setOperator(conditionRequest.operator());
            condition.setValue(conditionRequest.value().trim());

            costConditionRepository.save(condition);
        }
    }

    private CostParameterResponse toResponse(CostParameter parameter) {
        List<CostConditionResponse> conditions = costConditionRepository.findByCostParameterId(parameter.getId()).stream()
            .map(condition -> new CostConditionResponse(condition.getId(), condition.getSource(), condition.getField(), condition.getOperator(), condition.getValue()))
            .toList();
        return new CostParameterResponse(parameter.getId(), parameter.getCategory(), parameter.getLabel(), parameter.getValue(), parameter.getUnit(), parameter.isActive(), parameter.getAssignmentType(),
            conditions, parameter.isRequiresDriverConfirmation());
    }
}