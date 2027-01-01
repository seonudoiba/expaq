"use client";

import { useRouter } from "next/navigation";
import { useInfiniteQuery, useQueryClient } from "@tanstack/react-query";
import { Trash2 } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { useToast } from "@/components/ui/use-toast";
import { cn } from "@/lib/utils";
import { NOTIFICATION_KEYS } from "@/components/notifications/NotificationBell";
import { Notification, notificationLink, notificationService, timeAgo } from "@/services/notification-service";

const PAGE_SIZE = 20;

export default function NotificationsPage() {
  const router = useRouter();
  const { toast } = useToast();
  const queryClient = useQueryClient();

  const { data, isLoading, isError, fetchNextPage, hasNextPage, isFetchingNextPage } = useInfiniteQuery({
    queryKey: [...NOTIFICATION_KEYS.all, "page"],
    queryFn: ({ pageParam }) => notificationService.getNotifications(pageParam, PAGE_SIZE),
    initialPageParam: 0,
    getNextPageParam: (last) => (last.last ? undefined : last.number + 1),
  });

  const notifications = data?.pages.flatMap((p) => p.content) ?? [];
  const hasUnread = notifications.some((n) => !n.read);
  const refresh = () => queryClient.invalidateQueries({ queryKey: NOTIFICATION_KEYS.all });

  async function run(action: () => Promise<void>, failure: string) {
    try {
      await action();
    } catch {
      toast({ title: failure, variant: "destructive" });
    } finally {
      refresh();
    }
  }

  async function open(n: Notification) {
    if (!n.read) await run(() => notificationService.markAsRead(n.id), "Couldn't mark it as read");
    const link = notificationLink(n);
    if (link) router.push(link);
  }

  return (
    <div className="container mx-auto max-w-3xl px-4 py-8">
      <Card>
        <CardHeader className="flex flex-row items-center justify-between gap-4 space-y-0">
          <CardTitle>Notifications</CardTitle>
          <div className="flex gap-2">
            {hasUnread && (
              <Button variant="outline" size="sm" onClick={() => run(notificationService.markAllAsRead, "Couldn't mark all as read")}>
                Mark all read
              </Button>
            )}
            {notifications.length > 0 && (
              <Button
                variant="ghost"
                size="sm"
                onClick={() => {
                  if (window.confirm("Delete all notifications? This can't be undone.")) {
                    run(notificationService.deleteAllNotifications, "Couldn't delete notifications");
                  }
                }}
              >
                Clear all
              </Button>
            )}
          </div>
        </CardHeader>
        <CardContent className="p-0">
          {isLoading ? (
            <p className="px-6 py-10 text-center text-sm text-muted-foreground">Loading…</p>
          ) : isError ? (
            <p className="px-6 py-10 text-center text-sm text-destructive">Couldn&apos;t load notifications.</p>
          ) : notifications.length === 0 ? (
            <p className="px-6 py-10 text-center text-sm text-muted-foreground">
              No notifications yet. You&apos;ll hear about bookings, payments and payouts here.
            </p>
          ) : (
            <ul>
              {notifications.map((n) => (
                <li key={n.id} className={cn("flex items-start gap-3 border-t px-6 py-4", !n.read && "bg-muted/50")}>
                  <span
                    className={cn("mt-2 h-2 w-2 shrink-0 rounded-full", n.read ? "bg-transparent" : "bg-primary")}
                    aria-label={n.read ? undefined : "Unread"}
                  />
                  <button className="min-w-0 flex-1 text-left" onClick={() => open(n)}>
                    <p className="font-medium">{n.title}</p>
                    <p className="text-sm text-muted-foreground">{n.message}</p>
                    <p className="mt-1 text-xs text-muted-foreground">{timeAgo(n.createdAt)}</p>
                  </button>
                  <Button
                    variant="ghost"
                    size="icon"
                    aria-label="Delete notification"
                    onClick={() => run(() => notificationService.deleteNotification(n.id), "Couldn't delete it")}
                  >
                    <Trash2 className="h-4 w-4" />
                  </Button>
                </li>
              ))}
            </ul>
          )}
          {hasNextPage && (
            <div className="border-t p-4 text-center">
              <Button variant="outline" onClick={() => fetchNextPage()} disabled={isFetchingNextPage}>
                {isFetchingNextPage ? "Loading…" : "Load more"}
              </Button>
            </div>
          )}
        </CardContent>
      </Card>
    </div>
  );
}
