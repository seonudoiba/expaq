"use client";

import { useEffect, useState } from "react";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { commissionService, formatRate, PLAN_LABELS } from "@/services/commission-service";

/**
 * Commission is set by the host's subscription plan. The rates are defined in the
 * backend (CommissionServiceImpl.rateForPlan), so this page shows them read-only.
 */
export default function FeesSettingsPage() {
  const [rates, setRates] = useState<Record<string, number> | null>(null);
  const [error, setError] = useState(false);

  useEffect(() => {
    commissionService
      .getPlanRates()
      .then(setRates)
      .catch(() => setError(true));
  }, []);

  return (
    <div className="space-y-6">
      <div>
        <h1 className="text-2xl font-bold">Fees &amp; commission</h1>
        <p className="text-muted-foreground">
          Expaq keeps a commission on each completed booking. The rate depends on the host&apos;s subscription plan; a host
          without an active plan pays the Basic rate.
        </p>
      </div>

      <Card className="max-w-2xl">
        <CardHeader>
          <CardTitle>Commission by plan</CardTitle>
          <CardDescription>
            Rates are set in the backend code and apply to bookings when they complete. Changing them needs a code change and
            deploy.
          </CardDescription>
        </CardHeader>
        <CardContent>
          {error ? (
            <p className="text-sm text-destructive">Could not load commission rates.</p>
          ) : !rates ? (
            <p className="text-sm text-muted-foreground">Loading…</p>
          ) : (
            <Table>
              <TableHeader>
                <TableRow>
                  <TableHead>Plan</TableHead>
                  <TableHead className="text-right">Commission</TableHead>
                  <TableHead className="text-right">Host keeps</TableHead>
                </TableRow>
              </TableHeader>
              <TableBody>
                {Object.entries(rates).map(([plan, rate]) => (
                  <TableRow key={plan}>
                    <TableCell>{PLAN_LABELS[plan] ?? plan}</TableCell>
                    <TableCell className="text-right tabular-nums">{formatRate(rate)}</TableCell>
                    <TableCell className="text-right tabular-nums">{formatRate(1 - Number(rate))}</TableCell>
                  </TableRow>
                ))}
              </TableBody>
            </Table>
          )}
        </CardContent>
      </Card>
    </div>
  );
}
