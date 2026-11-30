export type Actor = {
  id: number;
  role: "OWNER" | "SUPERADMIN" | "ADMIN" | "MODERATOR";
  manageDestinations: boolean;
};
export type Row = Record<string, any>;
export type Page = { items: Row[]; offset: number; hasMore: boolean };
let token = "";
export function setToken(value: string) {
  token = value;
}
export async function api<T = any>(
  path: string,
  method = "GET",
  body?: unknown,
): Promise<T> {
  const response = await fetch("/api" + path, {
    method,
    headers: {
      "Content-Type": "application/json",
      ...(token ? { Authorization: "Bearer " + token } : {}),
    },
    body: body === undefined ? undefined : JSON.stringify(body),
    cache: "no-store",
  });
  const text = await response.text();
  let value: any;
  try {
    value = text ? JSON.parse(text) : null;
  } catch {
    throw new Error("Server javobi o‘qilmadi");
  }
  if (!response.ok)
    throw new Error(
      value?.error ||
        (response.status === 401
          ? "Sessiya tugagan. Mini App’ni qayta oching."
          : "Amal bajarilmadi"),
    );
  return value as T;
}
declare global {
  interface Window {
    Telegram?: {
      WebApp: {
        initData: string;
        ready(): void;
        expand(): void;
        close(): void;
        openTelegramLink?(url: string): void;
        colorScheme: string;
        setHeaderColor?(color: string): void;
      };
    };
  }
}
export function can(actor: Actor, permission: string) {
  const elevated = actor.role === "OWNER" || actor.role === "SUPERADMIN";
  return permission === "owner"
    ? actor.role === "OWNER"
    : permission === "super"
      ? elevated
      : permission === "destinations"
        ? elevated || (actor.role === "ADMIN" && actor.manageDestinations)
        : permission === "read" || actor.role !== "MODERATOR";
}
export const stamp = (value: unknown) =>
  value
    ? new Date(String(value)).toLocaleString("uz-UZ", {
        dateStyle: "short",
        timeStyle: "short",
      timeZone: "Asia/Tashkent",
      })
    : "—";
export const labels: Record<string, string> = {
  TEMPORARY: "Vaqtinchalik ulanish xatosi",
  NOT_MEMBER: "Guruhga a’zo emas",
  FORBIDDEN: "Kirishga ruxsat yo‘q",
  INVALID_SOURCE: "Manba turi noto‘g‘ri",
  PENDING: "Navbatda",
  WAITING_REVIEW: "Admin qarorini kutmoqda",
  RETRY_WAIT: "Limitni kutmoqda",
  SENDING: "Yuborilmoqda",
  SENT: "Yuborildi",
  UNKNOWN: "Tekshirish kerak",
  BLOCKED_PERMISSION: "Ruxsat kerak",
  REVIEWED: "Tekshirildi",
  CANCELLED: "Bekor qilingan",
  FAILED: "Xatolik",
  CUSTOMER_REQUEST: "Mijoz",
  DRIVER_OFFER: "Haydovchi",
  ADVERTISEMENT: "Reklama",
  SPAM: "Spam",
  OTHER: "Boshqa",
  UNCERTAIN: "Noaniq",
  OWNER: "Egasi",
  SUPERADMIN: "Super admin",
  ADMIN: "Admin",
  MODERATOR: "Moderator",
  ACTIVE: "Faol",
  WAITING_CONFIGURATION: "Sozlamani kutmoqda",
};
