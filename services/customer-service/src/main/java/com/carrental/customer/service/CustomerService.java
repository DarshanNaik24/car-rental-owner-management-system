package com.carrental.customer.service;

import com.carrental.common.exception.BusinessException;
import com.carrental.common.exception.ResourceNotFoundException;
import com.carrental.customer.dto.CustomerRequest;
import com.carrental.customer.dto.CustomerResponse;
import com.carrental.customer.entity.Customer;
import com.carrental.customer.repository.CustomerRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
@Transactional
public class CustomerService {

    private final CustomerRepository customerRepository;
    private final RestClient rentalClient;

    public CustomerService(CustomerRepository customerRepository,
                           @Value("${services.rental.url:http://localhost:8083}") String rentalServiceUrl,
                           @Value("${app.security.internal-token:}") String internalToken) {
        this.customerRepository = customerRepository;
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
    public List<CustomerResponse> getAllCustomers(String search) {
        String searchTerm = (search != null && !search.trim().isEmpty()) ? search.trim() : null;
        List<Customer> customers = customerRepository.searchCustomers(searchTerm);
        return customers.stream()
                .map(this::mapWithStats)
                .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public CustomerResponse getCustomerById(Long id) {
        Customer customer = getCustomerEntity(id);
        return mapWithStats(customer);
    }

    @Transactional(readOnly = true)
    public Customer getCustomerEntity(Long id) {
        return customerRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Customer not found with id: " + id));
    }

    public CustomerResponse createCustomer(CustomerRequest request) {
        String phone = request.getPrimaryPhone().trim();
        if (customerRepository.existsByPrimaryPhone(phone)) {
            throw new BusinessException("A customer with primary phone number " + phone + " already exists.");
        }

        Customer customer = new Customer();
        copyProperties(request, customer);
        Customer saved = customerRepository.save(customer);
        return CustomerResponse.fromEntity(saved);
    }

    public CustomerResponse updateCustomer(Long id, CustomerRequest request) {
        Customer customer = getCustomerEntity(id);

        String phone = request.getPrimaryPhone().trim();
        if (customerRepository.existsByPrimaryPhoneAndIdNot(phone, id)) {
            throw new BusinessException("Another customer already has primary phone " + phone);
        }

        copyProperties(request, customer);
        Customer updated = customerRepository.save(customer);
        return mapWithStats(updated);
    }

    public void deleteCustomer(Long id) {
        Customer customer = getCustomerEntity(id);
        // Cascade-delete rentals in rental-service (which also releases vehicles & cleans up payments/inspections)
        try {
            rentalClient.delete()
                    .uri("/api/rentals/internal/by-customer/{customerId}", id)
                    .retrieve()
                    .toBodilessEntity();
        } catch (Exception ignored) {
            // If rental-service is unreachable or has no rentals, proceed with customer deletion
        }
        customerRepository.delete(customer);
    }

    @SuppressWarnings("unchecked")
    private CustomerResponse mapWithStats(Customer c) {
        CustomerResponse resp = CustomerResponse.fromEntity(c);
        resp.setTotalRentals(0);
        resp.setTotalSpent(BigDecimal.ZERO);
        resp.setOutstandingBalance(BigDecimal.ZERO);
        try {
            Map<String, Object> body = rentalClient.get()
                    .uri("/api/rentals/internal/customer-stats/{customerId}", c.getId())
                    .retrieve()
                    .body(Map.class);
            if (body != null && body.get("data") instanceof Map<?, ?> stats) {
                if (stats.get("totalRentals") instanceof Number n) {
                    resp.setTotalRentals(n.intValue());
                }
                if (stats.get("totalSpent") != null) {
                    resp.setTotalSpent(new BigDecimal(stats.get("totalSpent").toString()));
                }
                if (stats.get("outstandingBalance") != null) {
                    resp.setOutstandingBalance(new BigDecimal(stats.get("outstandingBalance").toString()));
                }
            }
        } catch (Exception ignored) {
            // Graceful fallback when rental-service is unavailable
        }
        return resp;
    }

    private void copyProperties(CustomerRequest src, Customer target) {
        target.setFullName(src.getFullName().trim());
        target.setPrimaryPhone(src.getPrimaryPhone().trim());
        target.setAlternatePhone(src.getAlternatePhone() != null ? src.getAlternatePhone().trim() : null);
        target.setEmail(src.getEmail() != null ? src.getEmail().trim() : null);
        target.setAddress(src.getAddress() != null ? src.getAddress().trim() : null);
        target.setNotes(src.getNotes());
    }
}
