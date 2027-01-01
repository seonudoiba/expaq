import { apiClient } from '@/lib/api/client';
import { isAxiosError } from 'axios';

/**
 * Commission and payouts.
 * Commission rate = the host's subscription plan rate (Basic 10%, Premium 8%,
 * Professional 6%, Enterprise 4%). Hosts withdraw all available earnings at once;
 * an admin pays the withdrawal and records the transfer reference, or rejects it.
 */

export type CommissionStatus = 'PENDING' | 'PROCESSED' | 'PAID_OUT' | 'CANCELLED' | 'DISPUTED' | 'ON_HOLD';
export type WithdrawalStatus = 'PENDING' | 'PAID' | 'REJECTED';

export interface Commission {
  id: string;
  bookingId: string | null;
  hostId: string | null;
  hostName: string | null;
  activityId: string | null;
  activityTitle: string | null;
  bookingAmount: number;
  commissionRate: number;
  commissionAmount: number;
  hostEarnings: number;
  status: CommissionStatus;
  withdrawalId: string | null;
  processedAt: string | null;
  paidOutAt: string | null;
  createdAt: string;
}

export interface HostCommissionSummary {
  availableBalance: number;
  pendingWithdrawal: number;
  paidOutEarnings: number;
  totalEarnings: number;
  totalCommissions: number;
  paidCommissions: number;
  hasPendingWithdrawal: boolean;
  plan: 'BASIC' | 'PREMIUM' | 'PROFESSIONAL' | 'ENTERPRISE';
  planName: string;
  commissionRate: number;
}

export interface Withdrawal {
  id: string;
  hostId: string | null;
  hostName: string | null;
  hostEmail: string | null;
  amount: number;
  method: string;
  details: string | null;
  status: WithdrawalStatus;
  adminNote: string | null;
  paymentReference: string | null;
  commissionCount: number;
  requestedAt: string;
  processedAt: string | null;
}

export interface Page<T> {
  content: T[];
  totalElements: number;
  totalPages: number;
  number: number;
  size: number;
}

/** The server's error message, or a fallback. */
export function apiErrorMessage(error: unknown, fallback: string): string {
  if (isAxiosError(error)) {
    const data = error.response?.data as { message?: string } | string | undefined;
    if (typeof data === 'string' && data) return data;
    if (data && typeof data === 'object' && data.message) return data.message;
  }
  return fallback;
}

export const commissionService = {
  // ---- host
  getHostSummary: async (): Promise<HostCommissionSummary> =>
    (await apiClient.get<HostCommissionSummary>('/api/commissions/host/summary')).data,

  getHostCommissions: async (page = 0, size = 20, status?: CommissionStatus): Promise<Page<Commission>> => {
    const params = new URLSearchParams({ page: String(page), size: String(size) });
    if (status) params.append('status', status);
    return (await apiClient.get<Page<Commission>>(`/api/commissions/host?${params}`)).data;
  },

  getHostWithdrawals: async (): Promise<Withdrawal[]> =>
    (await apiClient.get<Withdrawal[]>('/api/commissions/host/withdrawals')).data,

  /** Withdraws the host's whole available balance. */
  requestWithdrawal: async (method: string, details: string): Promise<Withdrawal> =>
    (await apiClient.post<Withdrawal>('/api/commissions/host/withdraw-request', { method, details })).data,

  // ---- public
  getPlanRates: async (): Promise<Record<string, number>> =>
    (await apiClient.get<Record<string, number>>('/api/commissions/rates')).data,

  // ---- admin
  getWithdrawals: async (status?: WithdrawalStatus): Promise<Withdrawal[]> => {
    const query = status ? `?status=${status}` : '';
    return (await apiClient.get<Withdrawal[]>(`/api/commissions/admin/withdrawals${query}`)).data;
  },

  markWithdrawalPaid: async (withdrawalId: string, reference: string): Promise<Withdrawal> =>
    (await apiClient.post<Withdrawal>(`/api/commissions/admin/withdrawals/${withdrawalId}/pay`, { reference })).data,

  rejectWithdrawal: async (withdrawalId: string, reason: string): Promise<Withdrawal> =>
    (await apiClient.post<Withdrawal>(`/api/commissions/admin/withdrawals/${withdrawalId}/reject`, { reason })).data,

  getPlatformSummary: async (): Promise<Record<string, number>> =>
    (await apiClient.get<Record<string, number>>('/api/commissions/admin/summary')).data,
};

export const PLAN_LABELS: Record<string, string> = {
  BASIC: 'Basic Host',
  PREMIUM: 'Premium Host',
  PROFESSIONAL: 'Professional Host',
  ENTERPRISE: 'Enterprise Host',
};

/** Payouts are made in naira (Paystack). */
export function formatNaira(amount: number | null | undefined): string {
  return new Intl.NumberFormat('en-NG', { style: 'currency', currency: 'NGN' }).format(Number(amount ?? 0));
}

export function formatRate(rate: number | null | undefined): string {
  return `${Math.round(Number(rate ?? 0) * 1000) / 10}%`;
}
