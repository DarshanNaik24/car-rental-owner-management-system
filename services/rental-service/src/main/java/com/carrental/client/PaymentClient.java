package com.carrental.client;

import com.carrental.common.response.ApiResponse;
import com.carrental.dto.PaymentDto;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Map;

@Component
public class PaymentClient {

    private final RestClient restClient;

    public PaymentClient(@Value("${services.payment.url:http://localhost:8084}") String paymentServiceUrl,
                         @Value("${app.security.internal-token:}") String internalToken) {
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build());
        factory.setReadTimeout(Duration.ofSeconds(65));
        RestClient.Builder builder = RestClient.builder().baseUrl(paymentServiceUrl).requestFactory(factory);
        if (internalToken != null && !internalToken.isBlank()) {
            builder.defaultHeader("X-Internal-Token", internalToken);
        }
        this.restClient = builder.build();
    }

    public List<PaymentDto> getPaymentsByRental(Long rentalId) {
        try {
            ApiResponse<List<PaymentDto>> resp = restClient.get()
                    .uri("/api/payments/rental/{rentalId}", rentalId)
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {});
            return resp != null && resp.getData() != null ? resp.getData() : Collections.emptyList();
        } catch (Exception ex) {
            return Collections.emptyList();
        }
    }

    public List<PaymentDto> getAllPayments() {
        try {
            ApiResponse<List<PaymentDto>> resp = restClient.get()
                    .uri("/api/payments/internal/all")
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {});
            return resp != null && resp.getData() != null ? resp.getData() : Collections.emptyList();
        } catch (Exception ex) {
            return Collections.emptyList();
        }
    }

    public void recordPayment(Long rentalId,
                              BigDecimal amount,
                              LocalDateTime paymentDatetime,
                              String paymentMethod,
                              String referenceNumber,
                              String notes,
                              Long vehicleId,
                              String vehicleRegistration,
                              String vehicleName,
                              Long customerId,
                              String customerName,
                              String customerPhone,
                              BigDecimal rentalTotalAmount) {
        try {
            Map<String, Object> body = Map.of(
                    "rentalId", rentalId,
                    "amount", amount,
                    "paymentDatetime", paymentDatetime != null ? paymentDatetime.toString() : LocalDateTime.now().toString(),
                    "paymentMethod", paymentMethod != null ? paymentMethod : "CASH",
                    "referenceNumber", referenceNumber != null ? referenceNumber : "",
                    "notes", notes != null ? notes : ""
            );
            restClient.post()
                    .uri(uriBuilder -> uriBuilder.path("/api/payments/internal/record")
                            .queryParam("vehicleId", vehicleId)
                            .queryParam("vehicleRegistration", vehicleRegistration)
                            .queryParam("vehicleName", vehicleName)
                            .queryParam("customerId", customerId)
                            .queryParam("customerName", customerName)
                            .queryParam("customerPhone", customerPhone)
                            .queryParam("rentalTotalAmount", rentalTotalAmount)
                            .build())
                    .body(body)
                    .retrieve()
                    .toBodilessEntity();
        } catch (Exception ignored) {
            // In future, publish PaymentRequested event via Kafka for reliable async processing
        }
    }

    public void deletePaymentsByRental(Long rentalId) {
        try {
            restClient.delete()
                    .uri("/api/payments/internal/by-rental/{rentalId}", rentalId)
                    .retrieve()
                    .toBodilessEntity();
        } catch (Exception ignored) {
        }
    }
}
