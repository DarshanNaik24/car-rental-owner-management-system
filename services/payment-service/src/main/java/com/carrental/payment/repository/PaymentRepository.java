package com.carrental.payment.repository;

import com.carrental.payment.entity.Payment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.util.List;

@Repository
public interface PaymentRepository extends JpaRepository<Payment, Long>, JpaSpecificationExecutor<Payment> {

    List<Payment> findByRentalIdOrderByPaymentDatetimeDesc(Long rentalId);

    void deleteByRentalId(Long rentalId);

    @Query("SELECT COALESCE(SUM(p.amount), 0) FROM Payment p")
    BigDecimal sumTotalPayments();

    @Query("SELECT COALESCE(SUM(p.amount), 0) FROM Payment p WHERE p.rentalId = :rentalId")
    BigDecimal sumPaymentsByRentalId(@Param("rentalId") Long rentalId);

    @Query("SELECT COALESCE(SUM(p.amount), 0) FROM Payment p WHERE p.vehicleId = :vehicleId")
    BigDecimal sumPaymentsByVehicleId(@Param("vehicleId") Long vehicleId);
}
