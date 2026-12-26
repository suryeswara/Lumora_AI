import { useState } from "react";
import { Calendar, MapPin } from "@phosphor-icons/react";
import axios from "../axios";
import Button from "../ui/Button";
import { Field, Input } from "../ui/Field";
import { toast } from "../ui/toast";
import { apiError, formatAddress, formatDate, todayISO } from "../lib/format";

export default function DeliveryDateForm({ order, onUpdated }) {
  const baseUrl = import.meta.env.VITE_BASE_URL;
  const initialDate = order.expectedDeliveryDate || order.suggestedDeliveryDate || todayISO();
  const [date, setDate] = useState(initialDate);
  const [saving, setSaving] = useState(false);

  const handleSubmit = async (event) => {
    event.preventDefault();
    if (!date) return;
    setSaving(true);
    try {
      const { data } = await axios.patch(`${baseUrl}/api/orders/${order.orderId}/delivery-date`, {
        expectedDeliveryDate: date,
      });
      onUpdated(data);
      toast.success(`Delivery date saved (${formatDate(date)})`);
    } catch (error) {
      toast.error(apiError(error, "Could not update the delivery date."));
    } finally {
      setSaving(false);
    }
  };

  return (
    <div className="flex flex-col gap-3 border-t border-line pt-3">
      {order.shipping && (
        <p className="body-6 flex items-start gap-2 text-muted">
          <MapPin size={16} className="mt-1 shrink-0" aria-hidden="true" />
          <span>
            Delivering to {formatAddress(order.shipping)}
            <span className="caption-2 block text-subtle">Phone {order.shipping.phone}</span>
          </span>
        </p>
      )}
      <form onSubmit={handleSubmit} className="flex flex-wrap items-end gap-3">
        <Field
          label="Expected delivery date"
          htmlFor={`delivery-${order.orderId}`}
          hint={
            order.suggestedDeliveryDate
              ? `Suggested from pincode: ${formatDate(order.suggestedDeliveryDate)}`
              : undefined
          }
        >
          <Input
            id={`delivery-${order.orderId}`}
            type="date"
            min={todayISO()}
            value={date}
            onChange={(event) => setDate(event.target.value)}
            disabled={saving}
          />
        </Field>
        <Button type="submit" size="sm" disabled={saving || !date}>
          <Calendar size={16} aria-hidden="true" />
          {saving ? "Saving" : "Send date"}
        </Button>
      </form>
    </div>
  );
}
