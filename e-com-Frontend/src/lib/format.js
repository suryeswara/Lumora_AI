export function formatINR(value) {
  const amount = Number(value) || 0;
  return new Intl.NumberFormat("en-IN", {
    style: "currency",
    currency: "INR",
    minimumFractionDigits: Number.isInteger(amount) ? 0 : 2,
    maximumFractionDigits: 2,
  }).format(amount);
}

export function formatDate(value) {
  if (!value) return "";
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return "";
  return date.toLocaleDateString("en-IN", { day: "numeric", month: "short", year: "numeric" });
}

// The API returns product images as a base64 string plus a MIME type.
export function toImageSrc(product) {
  const raw = product?.productImage;
  if (!raw || typeof raw !== "string") return null;
  if (raw.startsWith("data:") || raw.startsWith("http")) return raw;
  return `data:${product.imageType || "image/jpeg"};base64,${raw}`;
}

export function apiError(error, fallback) {
  const data = error?.response?.data;
  if (typeof data === "string" && data) return data;
  if (data?.message) return data.message;
  return fallback;
}

// Today's date as YYYY-MM-DD in the browser's own time zone, for <input type="date" min=...>
export function todayISO() {
  return new Date(Date.now() - new Date().getTimezoneOffset() * 60000).toISOString().slice(0, 10);
}

// 14 min 05 s
export function formatRemaining(milliseconds) {
  const total = Math.max(0, Math.floor(milliseconds / 1000));
  const minutes = Math.floor(total / 60);
  const seconds = String(total % 60).padStart(2, "0");
  return `${minutes} min ${seconds} s`;
}

export function formatAddress(shipping) {
  if (!shipping) return "";
  const statePin = [shipping.state, shipping.pincode].filter(Boolean).join(" ");
  return [shipping.line1, shipping.line2, shipping.city, statePin].filter(Boolean).join(", ");
}
