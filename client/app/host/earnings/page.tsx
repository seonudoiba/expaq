"use client";

import { useCallback, useEffect, useState } from "react";
import Link from "next/link";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { Badge } from "@/components/ui/badge";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { useToast } from "@/components/ui/use-toast";
import {
  apiErrorMessage,
  Commission,
  CommissionStatus,
  commissionService,
  formatNaira,
  formatRate,
  HostCommissionSummary,
  Page,
  Withdrawal,
  WithdrawalStatus,
} from "@/services/commission-service";

const COMMISSION_STATUS: Record<CommissionStatus, { label: string; variant: "default" | "secondary" | "destructive" | "outline" }> = {
  PENDING: { label: "Processing", variant: "outline" },
  PROCESSED: { label: "Available", variant: "default" },
  PAID_OUT: { label: "Paid out", variant: "secondary" },
  CANCELLED: { label: "Refunded", variant: "outline" },
  DISPUTED: { label: "In dispute", variant: "destructive" },
  ON_HOLD: { label: "On hold", variant: "destructive" },
};

const WITHDRAWAL_STATUS: Record<WithdrawalStatus, { label: string; variant: "default" | "secondary" | "destructive" | "outline" }> = {
  PENDING: { label: "Waiting for payment", variant: "outline" },
  PAID: { label: "Paid", variant: "secondary" },
  REJECTED: { label: "Rejected", variant: "destructive" },
};

const PAGE_SIZE = 10;

function formatDate(value: string | null) {
  return value ? new Date(value).toLocaleDateString("en-NG", { day: "numeric", month: "short", year: "numeric" }) : "—";
}

export default function HostEarningsPage() {
  const { toast } = useToast();
  const [summary, setSummary] = useState<HostCommissionSummary | null>(null);
  const [withdrawals, setWithdrawals] = useState<Withdrawal[]>([]);
  const [commissions, setCommissions] = useState<Page<Commission> | null>(null);
  const [page, setPage] = useState(0);
  const [loading, setLoading] = useState(true);
  const [loadError, setLoadError] = useState<string | null>(null);

  const [bankName, setBankName] = useState("");
  const [accountNumber, setAccountNumber] = useState("");
  const [accountName, setAccountName] = useState("");
  const [submitting, setSubmitting] = useState(false);

  const loadSummary = useCallback(async () => {
    const [s, w] = await Promise.all([commissionService.getHostSummary(), commissionService.getHostWithdrawals()]);
    setSummary(s);
    setWithdrawals(w);
  }, []);

  useEffect(() => {
    setLoading(true);
    loadSummary()
      .then(() => setLoadError(null))
      .catch((e) => setLoadError(apiErrorMessage(e, "Could not load your earnings.")))
      .finally(() => setLoading(false));
  }, [loadSummary]);

  useEffect(() => {
    commissionService
      .getHostCommissions(page, PAGE_SIZE)
      .then(setCommissions)
      .catch(() => setCommissions({ content: [], totalElements: 0, totalPages: 0, number: 0, size: PAGE_SIZE }));
  }, [page]);

  const accountValid = bankName.trim() && /^\d{10}$/.test(accountNumber.trim()) && accountName.trim();

  async function handleWithdraw(e: React.FormEvent) {
    e.preventDefault();
    if (!accountValid || !summary) return;
    setSubmitting(true);
    try {
      const details = `Bank: ${bankName.trim()}\nAccount number: ${accountNumber.trim()}\nAccount name: ${accountName.trim()}`;
      const w = await commissionService.requestWithdrawal("BANK_TRANSFER", details);
      toast({ title: "Withdrawal requested", description: `${formatNaira(w.amount)} will be sent to your bank account once an admin processes it.` });
      await loadSummary();
      setPage(0);
    } catch (err) {
      toast({ title: "Withdrawal not requested", description: apiErrorMessage(err, "Please try again."), variant: "destructive" });
    } finally {
      setSubmitting(false);
    }
  }

  if (loading) {
    return <div className="container mx-auto px-4 py-8 text-muted-foreground">Loading your earnings…</div>;
  }

  if (loadError || !summary) {
    return (
      <div className="container mx-auto px-4 py-8">
        <p className="text-destructive">{loadError ?? "Could not load your earnings."}</p>
        <Button variant="secondary" className="mt-4" onClick={() => window.location.reload()}>
          Try again
        </Button>
      </div>
    );
  }

  const available = Number(summary.availableBalance);

  return (
    <div className="container mx-auto px-4 py-8 space-y-8">
      <div className="flex flex-col gap-2 sm:flex-row sm:items-end sm:justify-between">
        <div>
          <h1 className="text-2xl font-bold">Earnings</h1>
          <p className="text-muted-foreground">
            You&apos;re on the <strong>{summary.planName}</strong> plan. Expaq keeps {formatRate(summary.commissionRate)} of each
            booking; the rest is yours.
          </p>
        </div>
        <Link href="/host/dashboard" className="text-sm underline underline-offset-4">
          Back to dashboard
        </Link>
      </div>

      <div className="grid grid-cols-1 gap-4 md:grid-cols-3">
        <Card>
          <CardHeader className="pb-2">
            <CardDescription>Available to withdraw</CardDescription>
            <CardTitle className="text-3xl">{formatNaira(available)}</CardTitle>
          </CardHeader>
          <CardContent className="text-xs text-muted-foreground">Earnings from activities that have ended</CardContent>
        </Card>
        <Card>
          <CardHeader className="pb-2">
            <CardDescription>Waiting to be paid</CardDescription>
            <CardTitle className="text-3xl">{formatNaira(summary.pendingWithdrawal)}</CardTitle>
          </CardHeader>
          <CardContent className="text-xs text-muted-foreground">Requested, not yet sent to your bank</CardContent>
        </Card>
        <Card>
          <CardHeader className="pb-2">
            <CardDescription>Paid out to date</CardDescription>
            <CardTitle className="text-3xl">{formatNaira(summary.paidOutEarnings)}</CardTitle>
          </CardHeader>
          <CardContent className="text-xs text-muted-foreground">
            From {summary.paidCommissions} of {summary.totalCommissions} bookings
          </CardContent>
        </Card>
      </div>

      <Card>
        <CardHeader>
          <CardTitle>Withdraw</CardTitle>
          <CardDescription>
            A withdrawal sends your whole available balance to your bank account. You can have one withdrawal waiting at a time.
          </CardDescription>
        </CardHeader>
        <CardContent>
          {summary.hasPendingWithdrawal ? (
            <p className="text-sm">
              Your withdrawal of {formatNaira(summary.pendingWithdrawal)} is waiting to be paid. You can request another once it&apos;s
              paid.
            </p>
          ) : available <= 0 ? (
            <p className="text-sm text-muted-foreground">
              Nothing to withdraw yet. Earnings become available shortly after each booked activity ends.
            </p>
          ) : (
            <form onSubmit={handleWithdraw} className="grid max-w-xl gap-4">
              <div className="grid gap-2">
                <Label htmlFor="bankName">Bank</Label>
                <Input id="bankName" value={bankName} onChange={(e) => setBankName(e.target.value)} placeholder="e.g. GTBank" required />
              </div>
              <div className="grid gap-2">
                <Label htmlFor="accountNumber">Account number</Label>
                <Input
                  id="accountNumber"
                  inputMode="numeric"
                  maxLength={10}
                  value={accountNumber}
                  onChange={(e) => setAccountNumber(e.target.value.replace(/\D/g, ""))}
                  placeholder="10-digit NUBAN"
                  required
                />
              </div>
              <div className="grid gap-2">
                <Label htmlFor="accountName">Account name</Label>
                <Input id="accountName" value={accountName} onChange={(e) => setAccountName(e.target.value)} required />
              </div>
              <Button type="submit" disabled={!accountValid || submitting} className="w-full sm:w-auto">
                {submitting ? "Requesting…" : `Withdraw ${formatNaira(available)}`}
              </Button>
            </form>
          )}
        </CardContent>
      </Card>

      <Card>
        <CardHeader>
          <CardTitle>Withdrawals</CardTitle>
        </CardHeader>
        <CardContent className="overflow-x-auto">
          {withdrawals.length === 0 ? (
            <p className="text-sm text-muted-foreground">No withdrawals yet.</p>
          ) : (
            <Table>
              <TableHeader>
                <TableRow>
                  <TableHead>Requested</TableHead>
                  <TableHead className="text-right">Amount</TableHead>
                  <TableHead>Status</TableHead>
                  <TableHead>Reference or note</TableHead>
                </TableRow>
              </TableHeader>
              <TableBody>
                {withdrawals.map((w) => (
                  <TableRow key={w.id}>
                    <TableCell>{formatDate(w.requestedAt)}</TableCell>
                    <TableCell className="text-right tabular-nums">{formatNaira(w.amount)}</TableCell>
                    <TableCell>
                      <Badge variant={WITHDRAWAL_STATUS[w.status].variant}>{WITHDRAWAL_STATUS[w.status].label}</Badge>
                    </TableCell>
                    <TableCell className="text-sm text-muted-foreground">{w.paymentReference ?? w.adminNote ?? "—"}</TableCell>
                  </TableRow>
                ))}
              </TableBody>
            </Table>
          )}
        </CardContent>
      </Card>

      <Card>
        <CardHeader>
          <CardTitle>Earnings by booking</CardTitle>
          <CardDescription>One row per completed booking, newest first.</CardDescription>
        </CardHeader>
        <CardContent className="overflow-x-auto">
          {!commissions || commissions.content.length === 0 ? (
            <p className="text-sm text-muted-foreground">No completed bookings yet.</p>
          ) : (
            <>
              <Table>
                <TableHeader>
                  <TableRow>
                    <TableHead>Date</TableHead>
                    <TableHead>Activity</TableHead>
                    <TableHead className="text-right">Booking</TableHead>
                    <TableHead className="text-right">Expaq fee</TableHead>
                    <TableHead className="text-right">You earn</TableHead>
                    <TableHead>Status</TableHead>
                  </TableRow>
                </TableHeader>
                <TableBody>
                  {commissions.content.map((c) => (
                    <TableRow key={c.id}>
                      <TableCell>{formatDate(c.createdAt)}</TableCell>
                      <TableCell className="max-w-[16rem] truncate">{c.activityTitle ?? "—"}</TableCell>
                      <TableCell className="text-right tabular-nums">{formatNaira(c.bookingAmount)}</TableCell>
                      <TableCell className="text-right tabular-nums">
                        {formatNaira(c.commissionAmount)} <span className="text-xs text-muted-foreground">({formatRate(c.commissionRate)})</span>
                      </TableCell>
                      <TableCell className="text-right font-medium tabular-nums">{formatNaira(c.hostEarnings)}</TableCell>
                      <TableCell>
                        <Badge variant={COMMISSION_STATUS[c.status].variant}>
                          {c.status === "PROCESSED" && c.withdrawalId ? "Withdrawal requested" : COMMISSION_STATUS[c.status].label}
                        </Badge>
                      </TableCell>
                    </TableRow>
                  ))}
                </TableBody>
              </Table>
              {commissions.totalPages > 1 && (
                <div className="mt-4 flex items-center justify-between text-sm">
                  <span className="text-muted-foreground">
                    Page {commissions.number + 1} of {commissions.totalPages}
                  </span>
                  <div className="flex gap-2">
                    <Button variant="outline" size="sm" disabled={page === 0} onClick={() => setPage((p) => p - 1)}>
                      Previous
                    </Button>
                    <Button
                      variant="outline"
                      size="sm"
                      disabled={page + 1 >= commissions.totalPages}
                      onClick={() => setPage((p) => p + 1)}
                    >
                      Next
                    </Button>
                  </div>
                </div>
              )}
            </>
          )}
        </CardContent>
      </Card>
    </div>
  );
}
