package com.carrental.dashboard.service;

import com.carrental.client.FleetClient;
import com.carrental.client.PaymentClient;
import com.carrental.common.exception.ResourceNotFoundException;
import com.carrental.dashboard.dto.CarStatsResponse;
import com.carrental.dashboard.dto.MonthlyChartPoint;
import com.carrental.dashboard.dto.OverallStatsResponse;
import com.carrental.dto.PaymentDto;
import com.carrental.dto.VehicleDto;
import com.carrental.rental.dto.RentalResponse;
import com.carrental.rental.entity.Rental;
import com.carrental.rental.entity.RentalStatus;
import com.carrental.rental.repository.RentalRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

@Service
@Transactional(readOnly = true)
public class DashboardService {

    private final RentalRepository rentalRepository;
    private final FleetClient fleetClient;
    private final PaymentClient paymentClient;

    public DashboardService(RentalRepository rentalRepository,
                            FleetClient fleetClient,
                            PaymentClient paymentClient) {
        this.rentalRepository = rentalRepository;
        this.fleetClient = fleetClient;
        this.paymentClient = paymentClient;
    }

    public OverallStatsResponse getOverallStats() {
        OverallStatsResponse stats = new OverallStatsResponse();

        // Car stats from fleet-service
        List<VehicleDto> vehicles = fleetClient.getAllVehicles();
        stats.setTotalCars(vehicles.size());
        stats.setAvailableCars(vehicles.stream().filter(v -> "AVAILABLE".equals(v.getStatus())).count());
        stats.setRentedCars(vehicles.stream().filter(v -> "RENTED".equals(v.getStatus())).count());
        stats.setMaintenanceCars(vehicles.stream().filter(v -> "MAINTENANCE".equals(v.getStatus())).count());

        // Rental stats from local DB
        stats.setTotalRentals(rentalRepository.count());
        stats.setActiveRentals(rentalRepository.countByStatus(RentalStatus.ACTIVE));
        stats.setCompletedRentals(rentalRepository.countByStatus(RentalStatus.COMPLETED));
        stats.setCancelledRentals(rentalRepository.countByStatus(RentalStatus.CANCELLED));

        // Payments from payment-service
        List<PaymentDto> allPayments = paymentClient.getAllPayments();
        Map<Long, List<PaymentDto>> paymentsByRental = allPayments.stream()
                .collect(Collectors.groupingBy(PaymentDto::getRentalId));

        BigDecimal totalRentalAmount = rentalRepository.sumTotalRentalAmount();
        BigDecimal totalPaymentsReceived = allPayments.stream()
                .map(PaymentDto::getAmount)
                .filter(Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        stats.setTotalRentalAmount(totalRentalAmount != null ? totalRentalAmount : BigDecimal.ZERO);
        stats.setTotalPaymentsReceived(totalPaymentsReceived);
        stats.setTotalOutstanding(stats.getTotalRentalAmount().subtract(totalPaymentsReceived).max(BigDecimal.ZERO));

        Long totalKm = rentalRepository.sumTotalKilometers();
        stats.setTotalKilometersDriven(totalKm != null ? totalKm : 0L);

        List<Rental> recentRentalsList = rentalRepository.findRecentRentals(PageRequest.of(0, 5, Sort.by("createdAt").descending()));
        stats.setRecentRentals(recentRentalsList.stream()
                .map(r -> RentalResponse.fromEntity(r, paymentsByRental.getOrDefault(r.getId(), Collections.emptyList()), 0L))
                .collect(Collectors.toList()));

        buildMonthlyCharts(stats, allPayments);
        return stats;
    }

    public CarStatsResponse getCarStats(Long vehicleId) {
        VehicleDto vehicle = fleetClient.getVehicleById(vehicleId);
        if (vehicle == null) {
            throw new ResourceNotFoundException("Vehicle not found with id: " + vehicleId);
        }

        CarStatsResponse stats = new CarStatsResponse();
        stats.setVehicle(vehicle);
        stats.setCurrentStatus(vehicle.getStatus());

        List<Rental> rentals = rentalRepository.findByVehicleIdOrderByPickupDatetimeDesc(vehicleId);
        Map<Long, List<PaymentDto>> paymentsByRental = paymentClient.getAllPayments().stream()
                .collect(Collectors.groupingBy(PaymentDto::getRentalId));

        stats.setTotalRentals(rentals.size());

        BigDecimal totalIncome = BigDecimal.ZERO;
        BigDecimal totalPayments = BigDecimal.ZERO;
        long totalKm = 0;
        Rental activeRental = null;
        Rental lastRental = null;

        for (Rental r : rentals) {
            List<PaymentDto> rPayments = paymentsByRental.getOrDefault(r.getId(), Collections.emptyList());
            if (r.getStatus() != RentalStatus.CANCELLED) {
                if (r.getTotalRentalAmount() != null) {
                    totalIncome = totalIncome.add(r.getTotalRentalAmount());
                }
                for (PaymentDto p : rPayments) {
                    if (p.getAmount() != null) {
                        totalPayments = totalPayments.add(p.getAmount());
                    }
                }
            }
            if (r.getStatus() == RentalStatus.ACTIVE && activeRental == null) {
                activeRental = r;
            }
            if (r.getStatus() == RentalStatus.COMPLETED) {
                if (r.getTotalKilometers() != null) totalKm += r.getTotalKilometers();
                if (lastRental == null) lastRental = r;
            }
        }

        stats.setTotalRentalIncome(totalIncome);
        stats.setTotalPaymentsReceived(totalPayments);
        stats.setOutstandingPayments(totalIncome.subtract(totalPayments).max(BigDecimal.ZERO));
        stats.setTotalKilometersDriven(totalKm);

        if (activeRental != null) {
            stats.setActiveRental(RentalResponse.fromEntity(activeRental,
                    paymentsByRental.getOrDefault(activeRental.getId(), Collections.emptyList()), 0L));
        }
        if (lastRental != null) {
            stats.setLastRental(RentalResponse.fromEntity(lastRental,
                    paymentsByRental.getOrDefault(lastRental.getId(), Collections.emptyList()), 0L));
        }

        stats.setRecentRentalHistory(rentals.stream()
                .limit(10)
                .map(r -> RentalResponse.fromEntity(r, paymentsByRental.getOrDefault(r.getId(), Collections.emptyList()), 0L))
                .collect(Collectors.toList()));

        return stats;
    }

    private void buildMonthlyCharts(OverallStatsResponse stats, List<PaymentDto> allPayments) {
        DateTimeFormatter monthKeyFormatter = DateTimeFormatter.ofPattern("yyyy-MM");
        DateTimeFormatter monthDisplayFormatter = DateTimeFormatter.ofPattern("MMM yyyy");

        Map<String, MonthlyChartPoint> chartMap = new LinkedHashMap<>();
        LocalDateTime now = LocalDateTime.now();

        for (int i = 5; i >= 0; i--) {
            LocalDateTime monthDate = now.minusMonths(i);
            chartMap.put(monthDate.format(monthKeyFormatter),
                    new MonthlyChartPoint(monthDate.format(monthDisplayFormatter), BigDecimal.ZERO, BigDecimal.ZERO, 0L, 0L));
        }

        for (Rental r : rentalRepository.findAll()) {
            if (r.getStatus() == RentalStatus.CANCELLED) continue;
            LocalDateTime dt = r.getPickupDatetime() != null ? r.getPickupDatetime() : r.getCreatedAt();
            MonthlyChartPoint point = chartMap.get(dt.format(monthKeyFormatter));
            if (point != null) {
                if (r.getTotalRentalAmount() != null) point.setIncome(point.getIncome().add(r.getTotalRentalAmount()));
                if (r.getTotalKilometers() != null) point.setKilometers(point.getKilometers() + r.getTotalKilometers());
                point.setRentalCount(point.getRentalCount() + 1);
            }
        }

        for (PaymentDto p : allPayments) {
            LocalDateTime dt = p.getPaymentDatetime() != null ? p.getPaymentDatetime() : p.getCreatedAt();
            if (dt == null) continue;
            MonthlyChartPoint point = chartMap.get(dt.format(monthKeyFormatter));
            if (point != null && p.getAmount() != null) {
                point.setPayments(point.getPayments().add(p.getAmount()));
            }
        }

        List<MonthlyChartPoint> points = new ArrayList<>(chartMap.values());
        stats.setMonthlyIncomeChart(points);
        stats.setMonthlyDistanceChart(points);
    }
}
