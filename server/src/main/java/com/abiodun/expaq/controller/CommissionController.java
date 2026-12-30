package com.abiodun.expaq.controller;

import com.abiodun.expaq.dto.CommissionDTO;
import com.abiodun.expaq.dto.WithdrawalDTO;
import com.abiodun.expaq.model.Commission;
import com.abiodun.expaq.model.ExpaqUserDetails;
import com.abiodun.expaq.model.Withdrawal;
import com.abiodun.expaq.repository.CommissionRepository;
import com.abiodun.expaq.service.CommissionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Commission and payouts. Hosts see their earnings and request withdrawals;
 * admins see platform commission and pay or reject withdrawals.
 */
@RestController
@RequestMapping("/api/commissions")
@RequiredArgsConstructor
@Slf4j
@Tag(name = "Commission", description = "Commission, host earnings and payouts")
public class CommissionController {

    private final CommissionService commissionService;
    private final CommissionRepository commissionRepository;

    // ------------------------------------------------------------------ host

    @GetMapping("/host")
    @Operation(summary = "Commissions on the current host's bookings")
    @PreAuthorize("hasRole('HOST')")
    public ResponseEntity<Page<CommissionDTO>> getHostCommissions(
            @AuthenticationPrincipal ExpaqUserDetails user,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String status) {
        Pageable pageable = PageRequest.of(page, Math.min(size, 100));
        Page<Commission> commissions = status != null && !status.isBlank()
                ? commissionRepository.findByHostIdAndStatus(user.getId(), parseStatus(status), pageable)
                : commissionRepository.findByHostIdOrderByCreatedAtDesc(user.getId(), pageable);
        return ResponseEntity.ok(commissions.map(CommissionDTO::from));
    }

    @GetMapping("/host/summary")
    @Operation(summary = "Current host's balance, payouts and commission rate")
    @PreAuthorize("hasRole('HOST')")
    public ResponseEntity<Map<String, Object>> getHostCommissionSummary(@AuthenticationPrincipal ExpaqUserDetails user) {
        return ResponseEntity.ok(commissionService.getHostCommissionSummary(user.getId()));
    }

    @GetMapping("/host/earnings")
    @Operation(summary = "Current host's earnings for a period (week, month, year)")
    @PreAuthorize("hasRole('HOST')")
    public ResponseEntity<Map<String, Object>> getHostEarnings(
            @AuthenticationPrincipal ExpaqUserDetails user,
            @RequestParam(required = false) String period) {
        return ResponseEntity.ok(commissionService.getHostEarnings(user.getId(), period));
    }

    @PostMapping("/host/withdraw-request")
    @Operation(summary = "Withdraw all available earnings")
    @PreAuthorize("hasRole('HOST')")
    public ResponseEntity<WithdrawalDTO> createWithdrawalRequest(
            @AuthenticationPrincipal ExpaqUserDetails user,
            @RequestBody WithdrawalRequest request) {
        return ResponseEntity.ok(commissionService.createWithdrawalRequest(user.getId(), request.method(), request.details()));
    }

    @GetMapping("/host/withdrawals")
    @Operation(summary = "Current host's withdrawal history")
    @PreAuthorize("hasRole('HOST')")
    public ResponseEntity<List<WithdrawalDTO>> getHostWithdrawals(@AuthenticationPrincipal ExpaqUserDetails user) {
        return ResponseEntity.ok(commissionService.getHostWithdrawals(user.getId()));
    }

    // ---------------------------------------------------------------- public

    @GetMapping("/rates")
    @Operation(summary = "Commission rate for each subscription plan")
    public ResponseEntity<Map<String, BigDecimal>> getCommissionRates() {
        return ResponseEntity.ok(commissionService.getCommissionRates());
    }

    // ----------------------------------------------------------------- admin

    @GetMapping("/admin/all")
    @Operation(summary = "All commissions (admin)")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Page<CommissionDTO>> getAllCommissions(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) UUID hostId) {
        Pageable pageable = PageRequest.of(page, Math.min(size, 100));
        boolean byStatus = status != null && !status.isBlank();
        Page<Commission> commissions;
        if (hostId != null) {
            commissions = byStatus
                    ? commissionRepository.findByHostIdAndStatus(hostId, parseStatus(status), pageable)
                    : commissionRepository.findByHostIdOrderByCreatedAtDesc(hostId, pageable);
        } else {
            commissions = byStatus
                    ? commissionRepository.findByStatusOrderByCreatedAtDesc(parseStatus(status), pageable)
                    : commissionRepository.findAllByOrderByCreatedAtDesc(pageable);
        }
        return ResponseEntity.ok(commissions.map(CommissionDTO::from));
    }

    @GetMapping("/admin/summary")
    @Operation(summary = "Platform commission summary (admin)")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Map<String, Object>> getPlatformCommissionSummary(@RequestParam(required = false) String period) {
        return ResponseEntity.ok(commissionService.getPlatformCommissionSummary(period));
    }

    @GetMapping("/admin/analytics")
    @Operation(summary = "Commission analytics (admin)")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Map<String, Object>> getCommissionAnalytics(@RequestParam(required = false) String period) {
        return ResponseEntity.ok(commissionService.getCommissionAnalytics(period));
    }

    @PostMapping("/process/{bookingId}")
    @Operation(summary = "Create the commission for a completed booking by hand (admin)")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<CommissionDTO> processCommission(@PathVariable UUID bookingId) {
        return ResponseEntity.ok(CommissionDTO.from(commissionService.processBookingCommission(bookingId)));
    }

    @GetMapping("/admin/withdrawals")
    @Operation(summary = "Withdrawals, optionally by status: PENDING, PAID, REJECTED (admin)")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<List<WithdrawalDTO>> getWithdrawals(@RequestParam(required = false) String status) {
        Withdrawal.WithdrawalStatus parsed = null;
        if (status != null && !status.isBlank()) {
            try {
                parsed = Withdrawal.WithdrawalStatus.valueOf(status.toUpperCase());
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("Unknown withdrawal status: " + status);
            }
        }
        return ResponseEntity.ok(commissionService.getWithdrawals(parsed));
    }

    @PostMapping("/admin/withdrawals/{withdrawalId}/pay")
    @Operation(summary = "Record that a withdrawal was paid, with the transfer reference (admin)")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<WithdrawalDTO> markWithdrawalPaid(@PathVariable UUID withdrawalId, @RequestBody PayRequest request) {
        return ResponseEntity.ok(commissionService.markWithdrawalPaid(withdrawalId, request.reference()));
    }

    @PostMapping("/admin/withdrawals/{withdrawalId}/reject")
    @Operation(summary = "Reject a withdrawal; its earnings become available again (admin)")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<WithdrawalDTO> rejectWithdrawal(@PathVariable UUID withdrawalId, @RequestBody RejectRequest request) {
        return ResponseEntity.ok(commissionService.rejectWithdrawal(withdrawalId, request.reason()));
    }

    @PostMapping("/admin/{commissionId}/dispute")
    @Operation(summary = "Put a commission in dispute (admin)")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Void> disputeCommission(@PathVariable UUID commissionId, @RequestBody RejectRequest request) {
        commissionService.disputeCommission(commissionId, request.reason());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/admin/{commissionId}/resolve")
    @Operation(summary = "Resolve a disputed commission (admin)")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Void> resolveDispute(@PathVariable UUID commissionId, @RequestBody RejectRequest request) {
        commissionService.resolveDisputedCommission(commissionId, request.reason());
        return ResponseEntity.noContent().build();
    }

    // ----------------------------------------------------------------- errors

    @ExceptionHandler({IllegalArgumentException.class, IllegalStateException.class})
    public ResponseEntity<Map<String, String>> handleBadRequest(RuntimeException e) {
        log.warn("Commission request rejected: {}", e.getMessage());
        return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
    }

    private static Commission.CommissionStatus parseStatus(String status) {
        try {
            return Commission.CommissionStatus.valueOf(status.toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Unknown commission status: " + status);
        }
    }

    public record WithdrawalRequest(String method, String details) {}

    public record PayRequest(String reference) {}

    public record RejectRequest(String reason) {}
}
