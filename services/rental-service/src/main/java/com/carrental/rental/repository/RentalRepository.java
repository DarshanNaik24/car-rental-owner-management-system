package com.carrental.rental.repository;

import com.carrental.rental.entity.Rental;
import com.carrental.rental.entity.RentalStatus;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

@Repository
public interface RentalRepository extends JpaRepository<Rental, Long>, JpaSpecificationExecutor<Rental> {

    List<Rental> findByVehicleIdOrderByPickupDatetimeDesc(Long vehicleId);

    List<Rental> findByCustomerIdOrderByPickupDatetimeDesc(Long customerId);

    long countByCustomerId(Long customerId);

    long countByVehicleId(Long vehicleId);

    boolean existsByVehicleIdAndStatus(Long vehicleId, RentalStatus status);

    Optional<Rental> findFirstByVehicleIdAndStatus(Long vehicleId, RentalStatus status);

    long countByStatus(RentalStatus status);

    @Query("SELECT COALESCE(SUM(r.totalRentalAmount), 0) FROM Rental r WHERE r.status != 'CANCELLED'")
    BigDecimal sumTotalRentalAmount();

    @Query("SELECT COALESCE(SUM(r.totalKilometers), 0) FROM Rental r WHERE r.status = 'COMPLETED'")
    Long sumTotalKilometers();

    @Query("SELECT r FROM Rental r ORDER BY r.createdAt DESC")
    List<Rental> findRecentRentals(Pageable pageable);
}
