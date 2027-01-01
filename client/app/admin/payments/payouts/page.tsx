"use client";

import { useCallback, useEffect, useState } from "react";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { Badge } from "@/components/ui/badge";
import { Tabs, TabsList, TabsTrigger } from "@/components/ui/tabs";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from "@/components/ui/dialog";
import { useToast } from "@/components/ui/use-toast";
import {
  apiErrorMessage,
  commissionService,
  formatNaira,
  Withdrawal,
  WithdrawalStatus,
} from "@/services/commission-service";

type Filter = WithdrawalStatus | "ALL";
type Action = { kind: "pay" | "reject"; withdrawal: Withdrawal } | null;

const STATUS: Record<WithdrawalStatus, { label: string; variant: "default" | "secondary" | "destructive" | "outline" }> = {
  PENDING: { label: "To pay", variant: "default" },
  PAID: { label: "Paid", variant: "secondary" },
  REJECTED: { label: "Rejected", variant: "destructive" },
};

function formatDateTime(value: string | null) {
  return value
    ? new Date(value).toLocaleString("en-NG", { day: "numeric", month: "short", year: "numeric", hour: "2-digit", minute: "2-digit" })
    : "—";
}

export default function AdminPayoutsPage() {
  const { toast } = useToast();
  const [filter, setFilter] = useState<Filter>("PENDING");
  const [withdrawals, setWithdrawals] = useState<Withdrawal[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  const [action, setAction] = useState<Action>(null);
  const [text, setText] = useState("");
  const [saving, setSaving] = useState(false);

  const load = useCallback(async () => {
    setLoading(true);
    try {
      setWithdrawals(await commissionService.getWithdrawals(filter === "ALL" ? undefined : filter));
      setError(null);
    } catch (e) {
      setError(apiErrorMessage(e, "Could not load withdrawals."));
    } finally {
      setLoading(false);
    }
  }, [filter]);

  useEffect(() => {
    load();
  }, [load]);

  const pendingTotal = withdrawals.filter((w) => w.status === "PENDING").reduce((sum, w) => sum + Number(w.amount), 0);

  function open(kind: "pay" | "reject", withdrawal: Withdrawal) {
    setText("");
    setAction({ kind, withdrawal });
  }

  async function confirm() {
    if (!action || !text.trim()) return;
    setSaving(true);
    try {
      if (action.kind === "pay") {
        await commissionService.markWithdrawalPaid(action.withdrawal.id, text.trim());
        toast({ title: "Marked as paid", description: `${formatNaira(action.withdrawal.amount)} to ${action.withdrawal.hostName ?? "host"}.` });
      } else {
        await commissionService.rejectWithdrawal(action.withdrawal.id, text.trim());
        toast({ title: "Withdrawal rejected", description: "The host's earnings are available to withdraw again." });
      }
      setAction(null);
      await load();
    } catch (e) {
      toast({ title: "Not saved", description: apiErrorMessage(e, "Please try again."), variant: "destructive" });
    } finally {
      setSaving(false);
    }
  }

  return (
    <div className="space-y-6">
      <div>
        <h1 className="text-2xl font-bold">Host payouts</h1>
        <p className="text-muted-foreground">
          Send the money by bank transfer, then record the transfer reference here. Rejecting a withdrawal makes the host&apos;s
          earnings available to withdraw again.
        </p>
      </div>

      <Card>
        <CardHeader className="flex flex-col gap-4 sm:flex-row sm:items-center sm:justify-between">
          <div>
            <CardTitle>Withdrawals</CardTitle>
            {filter === "PENDING" && !loading && (
              <CardDescription>
                {withdrawals.length} waiting · {formatNaira(pendingTotal)} to pay
              </CardDescription>
            )}
          </div>
          <Tabs value={filter} onValueChange={(v) => setFilter(v as Filter)}>
            <TabsList>
              <TabsTrigger value="PENDING">To pay</TabsTrigger>
              <TabsTrigger value="PAID">Paid</TabsTrigger>
              <TabsTrigger value="REJECTED">Rejected</TabsTrigger>
              <TabsTrigger value="ALL">All</TabsTrigger>
            </TabsList>
          </Tabs>
        </CardHeader>
        <CardContent className="overflow-x-auto">
          {loading ? (
            <p className="text-sm text-muted-foreground">Loading…</p>
          ) : error ? (
            <p className="text-sm text-destructive">{error}</p>
          ) : withdrawals.length === 0 ? (
            <p className="text-sm text-muted-foreground">
              {filter === "PENDING" ? "No withdrawals waiting to be paid." : "No withdrawals."}
            </p>
          ) : (
            <Table>
              <TableHeader>
                <TableRow>
                  <TableHead>Requested</TableHead>
                  <TableHead>Host</TableHead>
                  <TableHead className="text-right">Amount</TableHead>
                  <TableHead>Pay to</TableHead>
                  <TableHead>Status</TableHead>
                  <TableHead className="text-right">Action</TableHead>
                </TableRow>
              </TableHeader>
              <TableBody>
                {withdrawals.map((w) => (
                  <TableRow key={w.id}>
                    <TableCell className="whitespace-nowrap">{formatDateTime(w.requestedAt)}</TableCell>
                    <TableCell>
                      <div className="font-medium">{w.hostName ?? "—"}</div>
                      <div className="text-xs text-muted-foreground">{w.hostEmail}</div>
                    </TableCell>
                    <TableCell className="text-right tabular-nums">
                      <div className="font-medium">{formatNaira(w.amount)}</div>
                      <div className="text-xs text-muted-foreground">
                        {w.commissionCount} booking{w.commissionCount === 1 ? "" : "s"}
                      </div>
                    </TableCell>
                    <TableCell className="whitespace-pre-line text-sm">{w.details ?? "—"}</TableCell>
                    <TableCell>
                      <Badge variant={STATUS[w.status].variant}>{STATUS[w.status].label}</Badge>
                      {(w.paymentReference || w.adminNote) && (
                        <div className="mt-1 text-xs text-muted-foreground">{w.paymentReference ?? w.adminNote}</div>
                      )}
                    </TableCell>
                    <TableCell className="text-right">
                      {w.status === "PENDING" ? (
                        <div className="flex justify-end gap-2">
                          <Button size="sm" onClick={() => open("pay", w)}>
                            Mark paid
                          </Button>
                          <Button size="sm" variant="outline" onClick={() => open("reject", w)}>
                            Reject
                          </Button>
                        </div>
                      ) : (
                        <span className="text-xs text-muted-foreground">{formatDateTime(w.processedAt)}</span>
                      )}
                    </TableCell>
                  </TableRow>
                ))}
              </TableBody>
            </Table>
          )}
        </CardContent>
      </Card>

      <Dialog open={action !== null} onOpenChange={(o) => !o && setAction(null)}>
        <DialogContent>
          {action && (
            <>
              <DialogHeader>
                <DialogTitle>
                  {action.kind === "pay" ? "Record payment" : "Reject withdrawal"} · {formatNaira(action.withdrawal.amount)}
                </DialogTitle>
                <DialogDescription>
                  {action.kind === "pay"
                    ? `Only do this after the bank transfer to ${action.withdrawal.hostName ?? "the host"} has gone through.`
                    : "The host sees this reason. Their earnings become available to withdraw again."}
                </DialogDescription>
              </DialogHeader>
              <div className="grid gap-2">
                <Label htmlFor="payout-text">{action.kind === "pay" ? "Transfer reference" : "Reason"}</Label>
                <Input
                  id="payout-text"
                  value={text}
                  onChange={(e) => setText(e.target.value)}
                  placeholder={action.kind === "pay" ? "e.g. bank session ID" : "e.g. account name does not match the host"}
                  autoFocus
                />
              </div>
              <DialogFooter>
                <Button variant="outline" onClick={() => setAction(null)} disabled={saving}>
                  Cancel
                </Button>
                <Button
                  variant={action.kind === "pay" ? "default" : "destructive"}
                  onClick={confirm}
                  disabled={!text.trim() || saving}
                >
                  {saving ? "Saving…" : action.kind === "pay" ? "Mark paid" : "Reject"}
                </Button>
              </DialogFooter>
            </>
          )}
        </DialogContent>
      </Dialog>
    </div>
  );
}
