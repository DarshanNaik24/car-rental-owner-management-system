package com.carrental.client;

import com.carrental.common.exception.BusinessException;
import com.carrental.common.response.ApiResponse;
import com.carrental.dto.VehicleDto;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;

import java.util.Collections;
import java.util.List;

@Component
public class FleetClient {

    private final RestClient restClient;

    public FleetClient(@Value("${services.fleet.url:http://localhost:8081}") String fleetServiceUrl,
                       @Value("${app.security.internal-token:}") String internalToken) {
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build());
        factory.setReadTimeout(Duration.ofSeconds(65));
        RestClient.Builder builder = RestClient.builder().baseUrl(fleetServiceUrl).requestFactory(factory);
        if (internalToken != null && !internalToken.isBlank()) {
            builder.defaultHeader("X-Internal-Token", internalToken);
        }
        this.restClient = builder.build();
    }

    public VehicleDto getVehicleById(Long id) {
        try {
            ApiResponse<VehicleDto> resp = restClient.get()
                    .uri("/api/vehicles/{id}", id)
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {});
            return resp != null ? resp.getData() : null;
        } catch (Exception ex) {
            throw new BusinessException("Could not fetch vehicle " + id + " from fleet-service: " + ex.getMessage());
        }
    }

    public List<VehicleDto> getAllVehicles() {
        try {
            ApiResponse<List<VehicleDto>> resp = restClient.get()
                    .uri("/api/vehicles")
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {});
            return resp != null && resp.getData() != null ? resp.getData() : Collections.emptyList();
        } catch (Exception ex) {
            return Collections.emptyList();
        }
    }

    public void updateVehicleStatus(Long id, String status) {
        try {
            restClient.patch()
                    .uri(uriBuilder -> uriBuilder.path("/api/vehicles/{id}/status").queryParam("status", status).build(id))
                    .retrieve()
                    .toBodilessEntity();
        } catch (Exception ex) {
            throw new BusinessException("Could not update vehicle status in fleet-service: " + ex.getMessage());
        }
    }

    public void updateVehicleOdometer(Long id, Integer odometer) {
        try {
            restClient.patch()
                    .uri(uriBuilder -> uriBuilder.path("/api/vehicles/{id}/odometer").queryParam("odometer", odometer).build(id))
                    .retrieve()
                    .toBodilessEntity();
        } catch (Exception ignored) {
        }
    }

    public long countInspectionsByRental(Long rentalId) {
        try {
            ApiResponse<Long> resp = restClient.get()
                    .uri("/api/inspections/rental/{rentalId}/count", rentalId)
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {});
            return resp != null && resp.getData() != null ? resp.getData() : 0L;
        } catch (Exception ignored) {
            return 0L;
        }
    }

    public void deleteRentalArtifacts(Long rentalId) {
        try {
            restClient.delete().uri("/api/inspections/rental/{rentalId}", rentalId).retrieve().toBodilessEntity();
        } catch (Exception ignored) {}
        try {
            restClient.delete().uri("/api/photos/rental/{rentalId}", rentalId).retrieve().toBodilessEntity();
        } catch (Exception ignored) {}
    }
}
