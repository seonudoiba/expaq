"use client";

import { useState } from "react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { Bell } from "lucide-react";
import { useQuery, useQueryClient } from "@tanstack/react-query";
import { Button } from "@/components/ui/button";
import { Popover, PopoverContent, PopoverTrigger } from "@/components/ui/popover";
import { cn } from "@/lib/utils";
import { Notification, notificationLink, notificationService, timeAgo } from "@/services/notification-service";

export const NOTIFICATION_KEYS = {
  count: ["notifications", "unread-count"] as const,
  latest: ["notifications", "latest"] as const,
  all: ["notifications"] as const,
};

/** Header bell: unread count (refreshed every minute) and the five latest notifications. */
export function NotificationBell() {
  const router = useRouter();
  const queryClient = useQueryClient();
  const [open, setOpen] = useState(false);

  const { data: unread = 0 } = useQuery({
    queryKey: NOTIFICATION_KEYS.count,
    queryFn: notificationService.getUnreadCount,
    refetchInterval: 60_000,
  });

  const { data: latest, isLoading, isError } = useQuery({
    queryKey: NOTIFICATION_KEYS.latest,
    queryFn: () => notificationService.getNotifications(0, 5),
    enabled: open,
  });

  const refresh = () => queryClient.invalidateQueries({ queryKey: NOTIFICATION_KEYS.all });

  async function openNotification(n: Notification) {
    if (!n.read) {
      try {
        await notificationService.markAsRead(n.id);
      } finally {
        refresh();
      }
    }
    const link = notificationLink(n);
    setOpen(false);
    if (link) router.push(link);
  }

  async function markAllRead() {
    await notificationService.markAllAsRead().catch(() => undefined);
    refresh();
  }

  return (
    <Popover open={open} onOpenChange={setOpen}>
      <PopoverTrigger asChild>
        <Button variant="ghost" size="icon" className="relative" aria-label={unread ? `Notifications, ${unread} unread` : "Notifications"}>
          <Bell className="h-5 w-5" />
          {unread > 0 && (
            <span className="absolute -right-0.5 -top-0.5 flex h-4 min-w-4 items-center justify-center rounded-full bg-primary px-1 text-[10px] font-semibold text-primary-foreground">
              {unread > 9 ? "9+" : unread}
            </span>
          )}
        </Button>
      </PopoverTrigger>
      <PopoverContent align="end" className="w-80 p-0">
        <div className="flex items-center justify-between border-b px-4 py-3">
          <span className="text-sm font-semibold">Notifications</span>
          {unread > 0 && (
            <button onClick={markAllRead} className="text-xs text-muted-foreground hover:text-foreground">
              Mark all read
            </button>
          )}
        </div>
        <div className="max-h-96 overflow-y-auto">
          {isLoading ? (
            <p className="px-4 py-6 text-center text-sm text-muted-foreground">Loading…</p>
          ) : isError ? (
            <p className="px-4 py-6 text-center text-sm text-muted-foreground">Couldn&apos;t load notifications.</p>
          ) : !latest || latest.content.length === 0 ? (
            <p className="px-4 py-6 text-center text-sm text-muted-foreground">You&apos;re all caught up.</p>
          ) : (
            latest.content.map((n) => (
              <button
                key={n.id}
                onClick={() => openNotification(n)}
                className={cn("block w-full border-b px-4 py-3 text-left last:border-0 hover:bg-muted", !n.read && "bg-muted/50")}
              >
                <div className="flex items-start gap-2">
                  {!n.read && <span className="mt-1.5 h-2 w-2 shrink-0 rounded-full bg-primary" aria-label="Unread" />}
                  <div className="min-w-0">
                    <p className="text-sm font-medium">{n.title}</p>
                    <p className="line-clamp-2 text-xs text-muted-foreground">{n.message}</p>
                    <p className="mt-1 text-[11px] text-muted-foreground">{timeAgo(n.createdAt)}</p>
                  </div>
                </div>
              </button>
            ))
          )}
        </div>
        <Link
          href="/notifications"
          onClick={() => setOpen(false)}
          className="block border-t px-4 py-2 text-center text-sm font-medium hover:bg-muted"
        >
          See all notifications
        </Link>
      </PopoverContent>
    </Popover>
  );
}
