import { apiClient } from '@/lib/api/client';

/** Matches the backend NotificationType enum. */
export type NotificationType =
  | 'BOOKING_CREATED'
  | 'BOOKING_UPDATED'
  | 'BOOKING_CANCELLED'
  | 'BOOKING_CONFIRMED'
  | 'MESSAGE_RECEIVED'
  | 'REVIEW_RECEIVED'
  | 'ACTIVITY_UPDATED'
  | 'SYSTEM_NOTIFICATION'
  | 'INFO'
  | 'WARNING'
  | 'ERROR'
  | 'SUCCESS';

export interface Notification {
  id: string;
  userId: string;
  title: string;
  message: string;
  type: NotificationType;
  /** Extra fields set by the server, e.g. { bookingId, link }. */
  data: { link?: string; [key: string]: unknown } | null;
  read: boolean;
  readAt: string | null;
  createdAt: string;
}

export interface NotificationPage {
  content: Notification[];
  totalElements: number;
  totalPages: number;
  number: number;
  size: number;
  first: boolean;
  last: boolean;
}

/** Client for /api/notifications. Errors are thrown to the caller. */
export const notificationService = {
  getNotifications: async (page = 0, size = 20): Promise<NotificationPage> =>
    (await apiClient.get<NotificationPage>(`/api/notifications?page=${page}&size=${size}`)).data,

  getUnreadCount: async (): Promise<number> =>
    Number((await apiClient.get<number>('/api/notifications/unread/count')).data ?? 0),

  markAsRead: async (notificationId: string): Promise<void> => {
    await apiClient.post(`/api/notifications/${notificationId}/read`);
  },

  markAllAsRead: async (): Promise<void> => {
    await apiClient.post('/api/notifications/read-all');
  },

  deleteNotification: async (notificationId: string): Promise<void> => {
    await apiClient.delete(`/api/notifications/${notificationId}`);
  },

  deleteAllNotifications: async (): Promise<void> => {
    await apiClient.delete('/api/notifications');
  },
};

/** A safe in-app link from a notification's data, if it has one. */
export function notificationLink(n: Notification): string | null {
  const link = n.data?.link;
  return typeof link === 'string' && link.startsWith('/') && !link.startsWith('//') ? link : null;
}

export function timeAgo(iso: string): string {
  const seconds = Math.max(0, Math.round((Date.now() - new Date(iso).getTime()) / 1000));
  if (seconds < 60) return 'just now';
  const minutes = Math.round(seconds / 60);
  if (minutes < 60) return `${minutes} min ago`;
  const hours = Math.round(minutes / 60);
  if (hours < 24) return `${hours} h ago`;
  const days = Math.round(hours / 24);
  if (days < 7) return `${days} d ago`;
  return new Date(iso).toLocaleDateString('en-NG', { day: 'numeric', month: 'short', year: 'numeric' });
}

export default notificationService;
