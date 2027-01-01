package com.carrental.payment.service;

import com.carrental.common.exception.BusinessException;
import com.carrental.common.exception.ResourceNotFoundException;
import com.carrental.payment.dto.PaymentRequest;
import com.carrental.payment.dto.PaymentResponse;
import com.carrental.payment.dto.PaymentSummaryResponse;
import com.carrental.payment.entity.Payment;
import com.carrental.payment.entity.PaymentMethod;
import com.carrental.payment.repository.PaymentRepository;
import com.carrental.payment.specification.PaymentSpecification;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

@Service
@Transactional
public class PaymentService {

    private final PaymentRepository paymentRepository;
    private final RestClient rentalClient;

    public PaymentService(PaymentRepository paymentRepository,
                          @Value("${services.rental.url:http://localhost:8083}") String rentalServiceUrl,
                          @Value("${app.security.internal-token:}") String internalToken) {
        this.paymentRepository = paymentRepository;
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build());
        factory.setReadTimeout(Duration.ofSeconds(65));
        RestClient.Builder builder = RestClient.builder().baseUrl(rentalServiceUrl).requestFactory(factory);
        if (internalToken != null && !internalToken.isBlank()) {
            builder.defaultHeader("X-Internal-Token", internalToken);
        }
        this.rentalClient = builder.build();
    }

    @SuppressWarnings("unchecked")
    public PaymentResponse recordPayment(PaymentRequest request) {
        Payment payment = new Payment();
        payment.setRentalId(request.getRentalId());
        payment.setAmount(request.getAmount());
        payment.setPaymentDatetime(request.getPaymentDatetime() != null ? request.getPaymentDatetime() : LocalDateTime.now());
        payment.setPaymentMethod(request.getPaymentMethod());
        payment.setReferenceNumber(request.getReferenceNumber() != null ? request.getReferenceNumber().trim() : null);
        payment.setNotes(request.getNotes());

        // Fetch rental snapshot from rental-service (future Kafka events can keep this synced asynchronously)
        try {
            Map<String, Object> body = rentalClient.get()
                    .uri("/api/rentals/{id}", request.getRentalId())
                    .retrieve()
                    .body(Map.class);
            if (body != null && body.get("data") instanceof Map<?, ?> rental) {
                Object status = rental.get("status");
                if ("CANCELLED".equals(String.valueOf(status))) {
                    throw new BusinessException("Cannot record payment for a cancelled rental.");
                }
                if (rental.get("totalRentalAmount") != null) {
                    payment.setRentalTotalAmount(new BigDecimal(rental.get("totalRentalAmount").toString()));
                }
                if (rental.get("vehicle") instanceof Map<?, ?> vehicle) {
                    if (vehicle.get("id") instanceof Number n) payment.setVehicleId(n.longValue());
                    if (vehicle.get("registrationNumber") != null) payment.setVehicleRegistration(vehicle.get("registrationNumber").toString());
                    if (vehicle.get("name") != null) payment.setVehicleName(vehicle.get("name").toString());
                }
                if (rental.get("customer") instanceof Map<?, ?> customer) {
                    if (customer.get("id") instanceof Number n) payment.setCustomerId(n.longValue());
                    if (customer.get("fullName") != null) payment.setCustomerName(customer.get("fullName").toString());
                    if (customer.get("primaryPhone") != null) payment.setCustomerPhone(customer.get("primaryPhone").toString());
                }
            }
        } catch (BusinessException ex) {
            throw ex;
        } catch (Exception ignored) {
            // Allow saving payment even during internal calls from rental-service
        }

        Payment saved = paymentRepository.save(payment);
        BigDecimal totalPaid = paymentRepository.sumPaymentsByRentalId(saved.getRentalId());
        return PaymentResponse.fromEntity(saved, totalPaid);
    }

    public PaymentResponse recordInternalPayment(PaymentRequest request,
                                                 Long vehicleId,
                                                 String vehicleRegistration,
                                                 String vehicleName,
                                                 Long customerId,
                                                 String customerName,
                                                 String customerPhone,
                                                 BigDecimal rentalTotalAmount) {
        Payment payment = new Payment();
        payment.setRentalId(request.getRentalId());
        payment.setVehicleId(vehicleId);
        payment.setVehicleRegistration(vehicleRegistration);
        payment.setVehicleName(vehicleName);
        payment.setCustomerId(customerId);
        payment.setCustomerName(customerName);
        payment.setCustomerPhone(customerPhone);
        payment.setRentalTotalAmount(rentalTotalAmount != null ? rentalTotalAmount : BigDecimal.ZERO);
        payment.setAmount(request.getAmount());
        payment.setPaymentDatetime(request.getPaymentDatetime() != null ? request.getPaymentDatetime() : LocalDateTime.now());
        payment.setPaymentMethod(request.getPaymentMethod());
        payment.setReferenceNumber(request.getReferenceNumber() != null ? request.getReferenceNumber().trim() : null);
        payment.setNotes(request.getNotes());

        Payment saved = paymentRepository.save(payment);
        BigDecimal totalPaid = paymentRepository.sumPaymentsByRentalId(saved.getRentalId());
        return PaymentResponse.fromEntity(saved, totalPaid);
    }

    @Transactional(readOnly = true)
    public List<PaymentResponse> getPaymentsByRental(Long rentalId) {
        BigDecimal totalPaid = paymentRepository.sumPaymentsByRentalId(rentalId);
        return paymentRepository.findByRentalIdOrderByPaymentDatetimeDesc(rentalId)
                .stream()
                .map(p -> PaymentResponse.fromEntity(p, totalPaid))
                .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public List<PaymentResponse> getAllPaymentsInternal() {
        List<Payment> all = paymentRepository.findAll();
        Map<Long, BigDecimal> paidByRental = new HashMap<>();
        for (Payment p : all) {
            if (p.getAmount() != null) {
                paidByRental.merge(p.getRentalId(), p.getAmount(), BigDecimal::add);
            }
        }
        return all.stream()
                .map(p -> PaymentResponse.fromEntity(p, paidByRental.getOrDefault(p.getRentalId(), BigDecimal.ZERO)))
                .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public Page<PaymentResponse> searchPayments(String search,
                                                Long rentalId,
                                                Long vehicleId,
                                                PaymentMethod method,
                                                LocalDateTime startDate,
                                                LocalDateTime endDate,
                                                Pageable pageable) {
        String searchTerm = (search != null && !search.trim().isEmpty()) ? search.trim() : null;
        var spec = PaymentSpecification.filter(searchTerm, rentalId, vehicleId, method, startDate, endDate);
        return paymentRepository.findAll(spec, pageable)
                .map(p -> PaymentResponse.fromEntity(p, paymentRepository.sumPaymentsByRentalId(p.getRentalId())));
    }

    @Transactional(readOnly = true)
    @SuppressWarnings("unchecked")
    public PaymentSummaryResponse getPaymentSummary() {
        PaymentSummaryResponse summary = new PaymentSummaryResponse();

        Map<Long, BigDecimal> paidByRental = new HashMap<>();
        BigDecimal totalPaymentsReceived = BigDecimal.ZERO;
        for (Payment p : paymentRepository.findAll()) {
            if (p.getAmount() != null) {
                paidByRental.merge(p.getRentalId(), p.getAmount(), BigDecimal::add);
                totalPaymentsReceived = totalPaymentsReceived.add(p.getAmount());
            }
        }

        BigDecimal totalRentalAmount = BigDecimal.ZERO;
        long totalRentals = 0;
        long fullyPaid = 0;
        long partiallyPaid = 0;
        long unpaid = 0;

        try {
            Map<String, Object> body = rentalClient.get()
                    .uri("/api/rentals/internal/all-summary")
                    .retrieve()
                    .body(Map.class);
            if (body != null && body.get("data") instanceof List<?> rentals) {
                totalRentals = rentals.size();
                for (Object item : rentals) {
                    if (!(item instanceof Map<?, ?> r)) continue;
                    if ("CANCELLED".equals(String.valueOf(r.get("status")))) continue;
                    Long rId = r.get("id") instanceof Number n ? n.longValue() : null;
                    BigDecimal rTotal = r.get("totalRentalAmount") != null
                            ? new BigDecimal(r.get("totalRentalAmount").toString())
                            : BigDecimal.ZERO;
                    totalRentalAmount = totalRentalAmount.add(rTotal);

                    BigDecimal rPaid = rId != null ? paidByRental.getOrDefault(rId, BigDecimal.ZERO) : BigDecimal.ZERO;
                    if (rPaid.compareTo(BigDecimal.ZERO) == 0) {
                        unpaid++;
                    } else if (rPaid.compareTo(rTotal) >= 0) {
                        fullyPaid++;
                    } else {
                        partiallyPaid++;
                    }
                }
            }
        } catch (Exception ignored) {
            // Fallback when rental-service is unreachable
        }

        summary.setTotalRentalsCount(totalRentals);
        summary.setTotalRentalAmount(totalRentalAmount);
        summary.setTotalPaymentsReceived(totalPaymentsReceived);
        summary.setTotalOutstanding(totalRentalAmount.subtract(totalPaymentsReceived).max(BigDecimal.ZERO));
        summary.setFullyPaidRentalsCount(fullyPaid);
        summary.setPartiallyPaidRentalsCount(partiallyPaid);
        summary.setUnpaidRentalsCount(unpaid);
        return summary;
    }

    public void deletePayment(Long id) {
        Payment payment = paymentRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Payment not found with id: " + id));
        paymentRepository.delete(payment);
    }

    public void deletePaymentsByRental(Long rentalId) {
        paymentRepository.deleteByRentalId(rentalId);
    }
}
