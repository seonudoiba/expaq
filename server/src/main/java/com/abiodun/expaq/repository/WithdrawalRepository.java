package com.abiodun.expaq.repository;

import com.abiodun.expaq.model.Withdrawal;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface WithdrawalRepository extends JpaRepository<Withdrawal, UUID> {

    List<Withdrawal> findByHostIdOrderByRequestedAtDesc(UUID hostId);

    List<Withdrawal> findByStatusOrderByRequestedAtAsc(Withdrawal.WithdrawalStatus status);

    List<Withdrawal> findAllByOrderByRequestedAtDesc();

    boolean existsByHostIdAndStatus(UUID hostId, Withdrawal.WithdrawalStatus status);
}
