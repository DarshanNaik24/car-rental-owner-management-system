package com.carrental.inspection.service;

import com.carrental.common.exception.BusinessException;
import com.carrental.common.exception.ResourceNotFoundException;
import com.carrental.inspection.dto.*;
import com.carrental.inspection.entity.*;
import com.carrental.inspection.repository.ChecklistItemRepository;
import com.carrental.inspection.repository.InspectionRepository;
import com.carrental.inspection.repository.InspectionResultRepository;
import com.carrental.vehicle.entity.Vehicle;
import com.carrental.vehicle.repository.VehicleRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;

import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

@Service
@Transactional
public class InspectionService {

    private final InspectionRepository inspectionRepository;
    private final InspectionResultRepository inspectionResultRepository;
    private final ChecklistItemRepository checklistItemRepository;
    private final VehicleRepository vehicleRepository;
    private final RestClient rentalClient;

    public InspectionService(InspectionRepository inspectionRepository,
                             InspectionResultRepository inspectionResultRepository,
                             ChecklistItemRepository checklistItemRepository,
                             VehicleRepository vehicleRepository,
                             @Value("${services.rental.url:http://localhost:8083}") String rentalServiceUrl,
                             @Value("${app.security.internal-token:}") String internalToken) {
        this.inspectionRepository = inspectionRepository;
        this.inspectionResultRepository = inspectionResultRepository;
        this.checklistItemRepository = checklistItemRepository;
        this.vehicleRepository = vehicleRepository;
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build());
        factory.setReadTimeout(Duration.ofSeconds(65));
        RestClient.Builder builder = RestClient.builder().baseUrl(rentalServiceUrl).requestFactory(factory);
        if (internalToken != null && !internalToken.isBlank()) {
            builder.defaultHeader("X-Internal-Token", internalToken);
        }
        this.rentalClient = builder.build();
    }

    @Transactional(readOnly = true)
    public List<ChecklistItemResponse> getActiveChecklistItems() {
        return checklistItemRepository.findByIsActiveTrueOrderByCategoryAscIdAsc()
                .stream()
                .map(ChecklistItemResponse::fromEntity)
                .collect(Collectors.toList());
    }

    public ChecklistItemResponse createCustomChecklistItem(ChecklistItemRequest request) {
        String name = request.getItemName().trim();
        if (checklistItemRepository.existsByItemNameIgnoreCase(name)) {
            throw new BusinessException("Checklist item '" + name + "' already exists.");
        }

        ChecklistItem item = new ChecklistItem();
        item.setItemName(name);
        String rawCat = request.getCategory();
        item.setCategory((rawCat != null && !rawCat.trim().isEmpty()) ? rawCat.trim().toUpperCase() : "OTHER");
        item.setIsDefault(false);
        item.setIsActive(true);

        ChecklistItem saved = checklistItemRepository.save(item);
        return ChecklistItemResponse.fromEntity(saved);
    }

    public void deleteChecklistItem(Long id) {
        ChecklistItem item = checklistItemRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Checklist item not found with id: " + id));
        item.setIsActive(false);
        checklistItemRepository.save(item);
    }

    public InspectionResponse createOrUpdateInspection(CreateInspectionRequest request) {
        if (request.getType() == InspectionType.INITIAL) {
            return saveInitialInspection(request);
        }
        if (request.getRentalId() == null) {
            throw new BusinessException("Rental ID is required for pickup and return inspections.");
        }
        if (request.getType() == InspectionType.RETURN
                && (request.getResults() == null || request.getResults().isEmpty())) {
            throw new BusinessException("Return inspection checklist is mandatory.");
        }

        Long vehicleId = request.getVehicleId();
        if (vehicleId == null) {
            vehicleId = fetchVehicleIdFromRental(request.getRentalId());
        }
        Long resolvedVehicleId = vehicleId;
        Vehicle vehicle = vehicleRepository.findById(resolvedVehicleId)
                .orElseThrow(() -> new ResourceNotFoundException("Vehicle not found with id: " + resolvedVehicleId));

        Optional<Inspection> existingOpt = inspectionRepository.findByRentalIdAndType(request.getRentalId(), request.getType());
        Inspection inspection = existingOpt.orElseGet(Inspection::new);

        inspection.setRentalId(request.getRentalId());
        inspection.setVehicle(vehicle);
        inspection.setType(request.getType());
        inspection.setInspectionDatetime(request.getInspectionDatetime() != null ? request.getInspectionDatetime() : LocalDateTime.now());
        inspection.setInspectorNotes(request.getInspectorNotes());

        return saveInspectionWithResults(inspection, existingOpt.isPresent(), request.getResults());
    }

    public InspectionResponse saveInitialInspection(CreateInspectionRequest request) {
        if (request.getVehicleId() == null) {
            throw new BusinessException("Vehicle ID is required for initial inspection.");
        }
        Vehicle vehicle = vehicleRepository.findById(request.getVehicleId())
                .orElseThrow(() -> new ResourceNotFoundException("Vehicle not found with id: " + request.getVehicleId()));

        Optional<Inspection> existingOpt = inspectionRepository.findByVehicleIdAndRentalIdIsNullAndType(
                vehicle.getId(), InspectionType.INITIAL);
        Inspection inspection = existingOpt.orElseGet(Inspection::new);

        inspection.setRentalId(null);
        inspection.setVehicle(vehicle);
        inspection.setType(InspectionType.INITIAL);
        inspection.setInspectionDatetime(request.getInspectionDatetime() != null ? request.getInspectionDatetime() : LocalDateTime.now());
        inspection.setInspectorNotes(request.getInspectorNotes());

        return saveInspectionWithResults(inspection, existingOpt.isPresent(), request.getResults());
    }

    @Transactional(readOnly = true)
    public InspectionResponse getInitialInspectionByVehicle(Long vehicleId) {
        return inspectionRepository.findByVehicleIdAndRentalIdIsNullAndType(vehicleId, InspectionType.INITIAL)
                .map(InspectionResponse::fromEntity)
                .orElse(null);
    }

    private InspectionResponse saveInspectionWithResults(Inspection inspection,
                                                         boolean isUpdate,
                                                         List<InspectionResultRequest> requestResults) {
        Inspection savedInspection = inspectionRepository.save(inspection);

        if (isUpdate) {
            inspectionResultRepository.deleteAll(savedInspection.getResults());
            savedInspection.getResults().clear();
        }

        List<InspectionResult> resultsToSave = new ArrayList<>();
        if (requestResults != null) {
            for (InspectionResultRequest resultReq : requestResults) {
                ChecklistItem item = checklistItemRepository.findById(resultReq.getChecklistItemId())
                        .orElseThrow(() -> new ResourceNotFoundException("Checklist item not found: " + resultReq.getChecklistItemId()));

                InspectionResult result = new InspectionResult();
                result.setInspection(savedInspection);
                result.setChecklistItem(item);
                result.setItemName(resultReq.getItemName() != null ? resultReq.getItemName() : item.getItemName());
                result.setStatus(resultReq.getStatus() != null ? resultReq.getStatus() : InspectionStatus.OK);
                result.setNotes(resultReq.getNotes());
                result.setPhotoUrl(resultReq.getPhotoUrl());

                resultsToSave.add(result);
            }
            List<InspectionResult> savedResults = inspectionResultRepository.saveAll(resultsToSave);
            savedInspection.setResults(savedResults);
        }

        return InspectionResponse.fromEntity(savedInspection);
    }

    @Transactional(readOnly = true)
    public InspectionResponse getInspectionById(Long id) {
        Inspection inspection = inspectionRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Inspection not found with id: " + id));
        return InspectionResponse.fromEntity(inspection);
    }

    @Transactional(readOnly = true)
    public List<InspectionResponse> getInspectionsByRental(Long rentalId) {
        return inspectionRepository.findByRentalIdOrderByInspectionDatetimeAsc(rentalId)
                .stream()
                .map(InspectionResponse::fromEntity)
                .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public List<InspectionResponse> getInspectionsByVehicle(Long vehicleId) {
        return inspectionRepository.findByVehicleIdOrderByInspectionDatetimeDesc(vehicleId)
                .stream()
                .map(InspectionResponse::fromEntity)
                .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public long countByRentalId(Long rentalId) {
        return inspectionRepository.countByRentalId(rentalId);
    }

    public void deleteByRentalId(Long rentalId) {
        inspectionRepository.deleteByRentalId(rentalId);
    }

    @Transactional(readOnly = true)
    public InspectionComparisonResponse compareInspections(Long rentalId) {
        Optional<Inspection> pickupOpt = inspectionRepository.findByRentalIdAndType(rentalId, InspectionType.PICKUP);
        Optional<Inspection> returnOpt = inspectionRepository.findByRentalIdAndType(rentalId, InspectionType.RETURN);

        // If no rental-specific PICKUP inspection was recorded, fall back to the vehicle's INITIAL (default) inspection
        Vehicle vehicle = pickupOpt.map(Inspection::getVehicle)
                .or(() -> returnOpt.map(Inspection::getVehicle))
                .orElse(null);
        Long resolvedVehicleId = vehicle != null ? vehicle.getId() : null;
        if (resolvedVehicleId == null) {
            try {
                resolvedVehicleId = fetchVehicleIdFromRental(rentalId);
                vehicle = vehicleRepository.findById(resolvedVehicleId).orElse(null);
            } catch (Exception ignored) {
            }
        }
        if (pickupOpt.isEmpty() && resolvedVehicleId != null) {
            pickupOpt = inspectionRepository.findByVehicleIdAndRentalIdIsNullAndType(
                    resolvedVehicleId, InspectionType.INITIAL);
        }

        InspectionComparisonResponse comparison = new InspectionComparisonResponse();
        comparison.setRentalId(rentalId);
        comparison.setHasPickupInspection(pickupOpt.isPresent());
        comparison.setHasReturnInspection(returnOpt.isPresent());

        if (vehicle != null) {
            comparison.setVehicleId(vehicle.getId());
            comparison.setVehicleRegistration(vehicle.getRegistrationNumber());
        }

        Map<Long, InspectionResult> pickupMap = new HashMap<>();
        if (pickupOpt.isPresent()) {
            comparison.setPickupInspectionId(pickupOpt.get().getId());
            for (InspectionResult r : pickupOpt.get().getResults()) {
                pickupMap.put(r.getChecklistItem().getId(), r);
            }
        }

        Map<Long, InspectionResult> returnMap = new HashMap<>();
        if (returnOpt.isPresent()) {
            comparison.setReturnInspectionId(returnOpt.get().getId());
            for (InspectionResult r : returnOpt.get().getResults()) {
                returnMap.put(r.getChecklistItem().getId(), r);
            }
        }

        List<ChecklistItem> allItems = checklistItemRepository.findByIsActiveTrueOrderByCategoryAscIdAsc();
        int newIssuesCount = 0;

        for (ChecklistItem item : allItems) {
            InspectionComparisonResponse.ComparisonItem compItem = new InspectionComparisonResponse.ComparisonItem();
            compItem.setChecklistItemId(item.getId());
            compItem.setItemName(item.getItemName());
            compItem.setCategory(item.getCategory());

            InspectionResult pRes = pickupMap.get(item.getId());
            if (pRes != null) {
                compItem.setPickupStatus(pRes.getStatus());
                compItem.setPickupNotes(pRes.getNotes());
                compItem.setPickupPhotoUrl(pRes.getPhotoUrl());
            }

            InspectionResult rRes = returnMap.get(item.getId());
            if (rRes != null) {
                compItem.setReturnStatus(rRes.getStatus());
                compItem.setReturnNotes(rRes.getNotes());
                compItem.setReturnPhotoUrl(rRes.getPhotoUrl());
            }

            if (rRes != null && rRes.getStatus() == InspectionStatus.NOT_OK) {
                if (pRes == null || pRes.getStatus() != InspectionStatus.NOT_OK) {
                    compItem.setNewIssue(true);
                    newIssuesCount++;
                }
            }

            comparison.getItems().add(compItem);
        }

        comparison.setNewIssuesCount(newIssuesCount);
        return comparison;
    }

    @SuppressWarnings("unchecked")
    private Long fetchVehicleIdFromRental(Long rentalId) {
        try {
            Map<String, Object> resp = rentalClient.get()
                    .uri("/api/rentals/{id}", rentalId)
                    .retrieve()
                    .body(Map.class);
            if (resp != null && resp.get("data") instanceof Map<?, ?> data) {
                if (data.get("vehicle") instanceof Map<?, ?> vehicle && vehicle.get("id") instanceof Number num) {
                    return num.longValue();
                }
            }
        } catch (Exception ex) {
            throw new BusinessException("Could not resolve vehicle for rental ID " + rentalId + ": " + ex.getMessage());
        }
        throw new ResourceNotFoundException("Vehicle not found for rental ID: " + rentalId);
    }
}
