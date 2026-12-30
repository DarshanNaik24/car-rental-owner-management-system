package com.carrental.rental.service;

import com.carrental.client.CustomerClient;
import com.carrental.client.FleetClient;
import com.carrental.client.PaymentClient;
import com.carrental.common.exception.BusinessException;
import com.carrental.common.exception.ResourceNotFoundException;
import com.carrental.dto.CustomerDto;
import com.carrental.dto.PaymentDto;
import com.carrental.dto.VehicleDto;
import com.carrental.rental.dto.CompleteRentalRequest;
import com.carrental.rental.dto.CreateRentalRequest;
import com.carrental.rental.dto.RentalResponse;
import com.carrental.rental.entity.Rental;
import com.carrental.rental.entity.RentalStatus;
import com.carrental.rental.repository.RentalRepository;
import com.carrental.rental.specification.RentalSpecification;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

@Service
@Transactional
public class RentalService {

    private final RentalRepository rentalRepository;
    private final FleetClient fleetClient;
    private final CustomerClient customerClient;
    private final PaymentClient paymentClient;

    public RentalService(RentalRepository rentalRepository,
                         FleetClient fleetClient,
                         CustomerClient customerClient,
                         PaymentClient paymentClient) {
        this.rentalRepository = rentalRepository;
        this.fleetClient = fleetClient;
        this.customerClient = customerClient;
        this.paymentClient = paymentClient;
    }

    public RentalResponse createRental(CreateRentalRequest request) {
        VehicleDto vehicle = fleetClient.getVehicleById(request.getVehicleId());
        if (vehicle == null) {
            throw new ResourceNotFoundException("Vehicle not found with id: " + request.getVehicleId());
        }
        if ("RENTED".equals(vehicle.getStatus())) {
            throw new BusinessException("Car " + vehicle.getRegistrationNumber() + " is currently rented and unavailable.");
        }
        if ("MAINTENANCE".equals(vehicle.getStatus())) {
            throw new BusinessException("Car " + vehicle.getRegistrationNumber() + " is currently under maintenance.");
        }
        if (rentalRepository.existsByVehicleIdAndStatus(vehicle.getId(), RentalStatus.ACTIVE)) {
            throw new BusinessException("There is already an active rental for this car.");
        }

        CustomerDto customer;
        if (request.getCustomerId() != null) {
            customer = customerClient.getCustomerById(request.getCustomerId());
            if (customer == null) {
                throw new ResourceNotFoundException("Customer not found with id: " + request.getCustomerId());
            }
        } else if (request.getNewCustomer() != null) {
            customer = customerClient.createCustomer(request.getNewCustomer());
            if (customer == null) {
                throw new BusinessException("Customer could not be created.");
            }
        } else {
            throw new BusinessException("Either an existing customerId or newCustomer details must be provided.");
        }

        if (request.getPickupDatetime().isAfter(request.getExpectedReturnDatetime())) {
            throw new BusinessException("Expected return date must be after pickup date.");
        }

        Rental rental = new Rental();
        rental.setVehicleId(vehicle.getId());
        rental.setVehicleRegistration(vehicle.getRegistrationNumber());
        rental.setVehicleName(vehicle.getName());
        rental.setVehicleManufacturer(vehicle.getManufacturer());
        rental.setCustomerId(customer.getId());
        rental.setCustomerName(customer.getFullName());
        rental.setCustomerPhone(customer.getPrimaryPhone());
        rental.setPickupDatetime(request.getPickupDatetime());
        rental.setExpectedReturnDatetime(request.getExpectedReturnDatetime());
        rental.setPickupOdometer(request.getPickupOdometer());
        rental.setPickupFuelLevel(request.getPickupFuelLevel());
        rental.setAgreedRentalAmount(request.getAgreedRentalAmount());
        rental.setDiscountAmount(request.getDiscountAmount() != null ? request.getDiscountAmount() : BigDecimal.ZERO);
        rental.setPickupNotes(request.getNotes());
        rental.setStatus(RentalStatus.ACTIVE);
        rental.calculateTotalAmount();

        Rental savedRental = rentalRepository.save(rental);

        fleetClient.updateVehicleStatus(vehicle.getId(), "RENTED");

        List<PaymentDto> initialPayments = new ArrayList<>();
        if (request.getInitialPayment() != null && request.getInitialPayment().compareTo(BigDecimal.ZERO) > 0) {
            paymentClient.recordPayment(
                    savedRental.getId(),
                    request.getInitialPayment(),
                    request.getPickupDatetime(),
                    request.getInitialPaymentMethod() != null ? request.getInitialPaymentMethod() : "CASH",
                    request.getInitialPaymentReference(),
                    "Initial advance payment recorded at rental creation",
                    vehicle.getId(),
                    vehicle.getRegistrationNumber(),
                    vehicle.getName(),
                    customer.getId(),
                    customer.getFullName(),
                    customer.getPrimaryPhone(),
                    savedRental.getTotalRentalAmount()
            );
            PaymentDto pd = new PaymentDto();
            pd.setRentalId(savedRental.getId());
            pd.setVehicleId(vehicle.getId());
            pd.setAmount(request.getInitialPayment());
            pd.setPaymentDatetime(request.getPickupDatetime());
            pd.setPaymentMethod(request.getInitialPaymentMethod() != null ? request.getInitialPaymentMethod() : "CASH");
            pd.setReferenceNumber(request.getInitialPaymentReference());
            initialPayments.add(pd);
        }

        return RentalResponse.fromEntity(savedRental, initialPayments, 0L);
    }

    public RentalResponse completeRental(Long id, CompleteRentalRequest request) {
        Rental rental = rentalRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Rental not found with id: " + id));

        if (rental.getStatus() != RentalStatus.ACTIVE) {
            throw new BusinessException("Cannot complete rental. Current status is " + rental.getStatus());
        }
        if (request.getReturnOdometer() < rental.getPickupOdometer()) {
            throw new BusinessException("Return odometer (" + request.getReturnOdometer() +
                    ") cannot be less than pickup odometer (" + rental.getPickupOdometer() + ")");
        }

        rental.setActualReturnDatetime(request.getActualReturnDatetime() != null ? request.getActualReturnDatetime() : LocalDateTime.now());
        rental.setReturnOdometer(request.getReturnOdometer());
        rental.setReturnFuelLevel(request.getReturnFuelLevel());

        if (request.getAdditionalCharges() != null) {
            rental.setAdditionalCharges(request.getAdditionalCharges());
        }
        if (request.getDiscountAdjustment() != null && request.getDiscountAdjustment().compareTo(BigDecimal.ZERO) > 0) {
            rental.setDiscountAmount(rental.getDiscountAmount().add(request.getDiscountAdjustment()));
        }

        rental.setDamageNotes(request.getDamageNotes());
        rental.setMissingAccessories(request.getMissingAccessories());
        rental.setReturnNotes(request.getReturnNotes());
        rental.setStatus(RentalStatus.COMPLETED);
        rental.calculateTotalAmount();

        Rental savedRental = rentalRepository.save(rental);

        fleetClient.updateVehicleOdometer(rental.getVehicleId(), request.getReturnOdometer());
        String nextStatus = Boolean.TRUE.equals(request.getMarkVehicleMaintenance()) ? "MAINTENANCE" : "AVAILABLE";
        fleetClient.updateVehicleStatus(rental.getVehicleId(), nextStatus);

        if (request.getPaymentReceived() != null && request.getPaymentReceived().compareTo(BigDecimal.ZERO) > 0) {
            paymentClient.recordPayment(
                    savedRental.getId(),
                    request.getPaymentReceived(),
                    request.getActualReturnDatetime(),
                    request.getPaymentMethod() != null ? request.getPaymentMethod() : "CASH",
                    request.getPaymentReference(),
                    "Payment received during vehicle return",
                    savedRental.getVehicleId(),
                    savedRental.getVehicleRegistration(),
                    savedRental.getVehicleName(),
                    savedRental.getCustomerId(),
                    savedRental.getCustomerName(),
                    savedRental.getCustomerPhone(),
                    savedRental.getTotalRentalAmount()
            );
        }

        return toResponse(savedRental);
    }

    public RentalResponse cancelRental(Long id, String reason) {
        Rental rental = rentalRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Rental not found with id: " + id));

        if (rental.getStatus() == RentalStatus.COMPLETED) {
            throw new BusinessException("Cannot cancel a completed rental.");
        }

        rental.setStatus(RentalStatus.CANCELLED);
        if (reason != null && !reason.trim().isEmpty()) {
            String note = rental.getReturnNotes() != null
                    ? rental.getReturnNotes() + " | Cancellation Reason: " + reason
                    : "Cancellation Reason: " + reason;
            rental.setReturnNotes(note);
        }

        fleetClient.updateVehicleStatus(rental.getVehicleId(), "AVAILABLE");

        Rental saved = rentalRepository.save(rental);
        return toResponse(saved);
    }

    @Transactional(readOnly = true)
    public RentalResponse getRentalById(Long id) {
        Rental rental = rentalRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Rental not found with id: " + id));
        return toResponse(rental);
    }

    @Transactional(readOnly = true)
    public Page<RentalResponse> searchRentals(String search,
                                              Long vehicleId,
                                              Long customerId,
                                              RentalStatus status,
                                              LocalDateTime startDate,
                                              LocalDateTime endDate,
                                              Pageable pageable) {
        String searchTerm = (search != null && !search.trim().isEmpty()) ? search.trim() : null;
        var spec = RentalSpecification.filter(searchTerm, vehicleId, customerId, status, startDate, endDate);
        return rentalRepository.findAll(spec, pageable).map(this::toResponse);
    }

    @Transactional(readOnly = true)
    public List<RentalResponse> getRentalsByVehicle(Long vehicleId) {
        return rentalRepository.findByVehicleIdOrderByPickupDatetimeDesc(vehicleId)
                .stream()
                .map(this::toResponse)
                .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public List<RentalResponse> getRentalsByCustomer(Long customerId) {
        return rentalRepository.findByCustomerIdOrderByPickupDatetimeDesc(customerId)
                .stream()
                .map(this::toResponse)
                .collect(Collectors.toList());
    }

    public void deleteRental(Long id) {
        Rental rental = rentalRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Rental not found with id: " + id));

        if (rental.getStatus() == RentalStatus.ACTIVE) {
            fleetClient.updateVehicleStatus(rental.getVehicleId(), "AVAILABLE");
        }
        paymentClient.deletePaymentsByRental(id);
        fleetClient.deleteRentalArtifacts(id);
        rentalRepository.delete(rental);
    }

    public void deleteRentalsByCustomer(Long customerId) {
        List<Rental> rentals = rentalRepository.findByCustomerIdOrderByPickupDatetimeDesc(customerId);
        for (Rental rental : rentals) {
            deleteRental(rental.getId());
        }
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getCustomerStats(Long customerId) {
        List<Rental> rentals = rentalRepository.findByCustomerIdOrderByPickupDatetimeDesc(customerId);
        BigDecimal totalSpent = BigDecimal.ZERO;
        BigDecimal totalPaid = BigDecimal.ZERO;
        for (Rental r : rentals) {
            if (r.getTotalRentalAmount() != null) {
                totalSpent = totalSpent.add(r.getTotalRentalAmount());
            }
            for (PaymentDto p : paymentClient.getPaymentsByRental(r.getId())) {
                if (p.getAmount() != null) {
                    totalPaid = totalPaid.add(p.getAmount());
                }
            }
        }
        Map<String, Object> stats = new HashMap<>();
        stats.put("totalRentals", rentals.size());
        stats.put("totalSpent", totalSpent);
        stats.put("outstandingBalance", totalSpent.subtract(totalPaid).max(BigDecimal.ZERO));
        return stats;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> getAllRentalsSummaryInternal() {
        return rentalRepository.findAll().stream().map(r -> {
            Map<String, Object> m = new HashMap<>();
            m.put("id", r.getId());
            m.put("status", r.getStatus().name());
            m.put("totalRentalAmount", r.getTotalRentalAmount());
            return m;
        }).collect(Collectors.toList());
    }

    public RentalResponse toResponse(Rental rental) {
        List<PaymentDto> payments = paymentClient.getPaymentsByRental(rental.getId());
        long inspectionCount = fleetClient.countInspectionsByRental(rental.getId());
        return RentalResponse.fromEntity(rental, payments, inspectionCount);
    }
}
