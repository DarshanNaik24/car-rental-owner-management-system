package com.carrental.client;

import com.carrental.common.exception.BusinessException;
import com.carrental.common.response.ApiResponse;
import com.carrental.dto.CustomerDto;
import com.carrental.dto.CustomerRequestDto;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;

@Component
public class CustomerClient {

    private final RestClient restClient;

    public CustomerClient(@Value("${services.customer.url:http://localhost:8082}") String customerServiceUrl,
                          @Value("${app.security.internal-token:}") String internalToken) {
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build());
        factory.setReadTimeout(Duration.ofSeconds(65));
        RestClient.Builder builder = RestClient.builder().baseUrl(customerServiceUrl).requestFactory(factory);
        if (internalToken != null && !internalToken.isBlank()) {
            builder.defaultHeader("X-Internal-Token", internalToken);
        }
        this.restClient = builder.build();
    }

    public CustomerDto getCustomerById(Long id) {
        try {
            ApiResponse<CustomerDto> resp = restClient.get()
                    .uri("/api/customers/internal/{id}", id)
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {});
            return resp != null ? resp.getData() : null;
        } catch (Exception ex) {
            throw new BusinessException("Could not fetch customer " + id + " from customer-service: " + ex.getMessage());
        }
    }

    public CustomerDto createCustomer(CustomerRequestDto request) {
        try {
            ApiResponse<CustomerDto> resp = restClient.post()
                    .uri("/api/customers")
                    .body(request)
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {});
            return resp != null ? resp.getData() : null;
        } catch (Exception ex) {
            throw new BusinessException("Could not create customer in customer-service: " + ex.getMessage());
        }
    }
}
