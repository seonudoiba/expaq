package com.abiodun.expaq.service.impl;

import com.abiodun.expaq.model.Subscription;
import com.abiodun.expaq.model.User;
import com.abiodun.expaq.repository.ActivityRepository;
import com.abiodun.expaq.repository.SubscriptionRepository;
import com.abiodun.expaq.repository.UserRepository;
import com.abiodun.expaq.service.EmailService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;

import static com.abiodun.expaq.support.Fixtures.user;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Commission follows the plan, so paid plans must not activate without payment. */
@ExtendWith(MockitoExtension.class)
class SubscriptionPaymentGuardTest {

    @Mock SubscriptionRepository subscriptionRepository;
    @Mock UserRepository userRepository;
    @Mock ActivityRepository activityRepository;
    @Mock EmailService emailService;
    @InjectMocks SubscriptionServiceImpl service;

    @Test
    void paidPlanIsRefusedAndNeverActivated() {
        User host = user("Ada");
        when(userRepository.findById(host.getId())).thenReturn(Optional.of(host));
        when(subscriptionRepository.findActiveSubscriptionByUserId(any(), any())).thenReturn(Optional.empty());
        when(subscriptionRepository.save(any())).thenAnswer(i -> i.getArgument(0));

        assertThatThrownBy(() -> service.createSubscription(host.getId(), Subscription.PlanType.ENTERPRISE,
                Subscription.BillingCycle.MONTHLY, null))
                .isInstanceOf(IllegalStateException.class);

        verify(subscriptionRepository, never()).save(argThat(s -> s.getStatus() == Subscription.SubscriptionStatus.ACTIVE));
    }

    @Test
    void freeBasicPlanActivates() {
        User host = user("Ada");
        when(userRepository.findById(host.getId())).thenReturn(Optional.of(host));
        when(subscriptionRepository.findActiveSubscriptionByUserId(any(), any())).thenReturn(Optional.empty());
        when(subscriptionRepository.save(any())).thenAnswer(i -> i.getArgument(0));

        Subscription s = service.createSubscription(host.getId(), Subscription.PlanType.BASIC,
                Subscription.BillingCycle.MONTHLY, null);

        assertThat(s.getStatus()).isEqualTo(Subscription.SubscriptionStatus.ACTIVE);
    }
}
