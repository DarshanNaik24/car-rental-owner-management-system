package com.carrental.payment.specification;

import com.carrental.payment.entity.Payment;
import com.carrental.payment.entity.PaymentMethod;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.jpa.domain.Specification;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

public class PaymentSpecification {

    public static Specification<Payment> filter(
            String search,
            Long rentalId,
            Long vehicleId,
            PaymentMethod method,
            LocalDateTime startDate,
            LocalDateTime endDate) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();

            if (rentalId != null) {
                predicates.add(cb.equal(root.get("rentalId"), rentalId));
            }
            if (vehicleId != null) {
                predicates.add(cb.equal(root.get("vehicleId"), vehicleId));
            }
            if (method != null) {
                predicates.add(cb.equal(root.get("paymentMethod"), method));
            }
            if (startDate != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("paymentDatetime"), startDate));
            }
            if (endDate != null) {
                predicates.add(cb.lessThanOrEqualTo(root.get("paymentDatetime"), endDate));
            }
            if (search != null && !search.trim().isEmpty()) {
                String pattern = "%" + search.trim().toLowerCase() + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("customerName")), pattern),
                        cb.like(root.get("customerPhone"), pattern),
                        cb.like(cb.lower(root.get("vehicleRegistration")), pattern),
                        cb.like(cb.lower(root.get("referenceNumber")), pattern)
                ));
            }

            return cb.and(predicates.toArray(new Predicate[0]));
        };
    }
}
