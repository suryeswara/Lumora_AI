import { useRef, useState } from "react";
import { CreditCard, DeviceMobile } from "@phosphor-icons/react";
import axios from "../axios";
import Button from "../ui/Button";
import Alert from "../ui/Alert";
import { Field, Input } from "../ui/Field";
import { formatINR, formatRemaining } from "../lib/format";
import useNow from "../hooks/useNow";

function newIdempotencyKey() {
  if (typeof crypto !== "undefined" && crypto.randomUUID) return crypto.randomUUID();
  return `${Date.now()}-${Math.random().toString(16).slice(2)}`;
}

export default function PaymentStep({ order, onPaid }) {
  const baseUrl = import.meta.env.VITE_BASE_URL;
  const now = useNow(1000);
  const [method, setMethod] = useState("CARD");
  const [cardNumber, setCardNumber] = useState("");
  const [cardExpiry, setCardExpiry] = useState("");
  const [cardCvv, setCardCvv] = useState("");
  const [upiId, setUpiId] = useState("");
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const keyRef = useRef(newIdempotencyKey());

  const remaining = order.paymentDeadline
    ? Math.max(0, new Date(order.paymentDeadline).getTime() - now)
    : null;

  const handlePay = async (event) => {
    event.preventDefault();
    setBusy(true);
    setError("");
    const payload =
      method === "CARD"
        ? { orderId: order.orderId, method, cardNumber, cardExpiry, cardCvv }
        : { orderId: order.orderId, method, upiId };

    try {
      const { data } = await axios.post(`${baseUrl}/api/payments/pay`, payload, {
        headers: { "Idempotency-Key": keyRef.current },
      });
      onPaid(data);
    } catch (err) {
      keyRef.current = newIdempotencyKey();
      const message = err.response?.data?.message || "Payment could not be completed. Please try again.";
      setError(message);
    } finally {
      setBusy(false);
    }
  };

  return (
    <form onSubmit={handlePay} className="flex flex-col gap-4" noValidate>
      <div className="flex items-center justify-between rounded-xl border border-line bg-raised p-4">
        <span className="body-6 text-muted">Amount due</span>
        <span className="heading-6">{formatINR(order.total)}</span>
      </div>

      {remaining !== null && (
        <p className="caption-1 text-warning">
          {remaining > 0 ? `Time left to pay: ${formatRemaining(remaining)}` : "The payment window has closed."}
        </p>
      )}

      <div className="grid grid-cols-2 gap-2">
        <Button
          type="button"
          variant={method === "CARD" ? "primary" : "secondary"}
          size="sm"
          onClick={() => {
            setMethod("CARD");
            setError("");
          }}
        >
          <CreditCard size={16} aria-hidden="true" />
          Card
        </Button>
        <Button
          type="button"
          variant={method === "UPI" ? "primary" : "secondary"}
          size="sm"
          onClick={() => {
            setMethod("UPI");
            setError("");
          }}
        >
          <DeviceMobile size={16} aria-hidden="true" />
          UPI
        </Button>
      </div>

      {method === "CARD" ? (
        <div className="flex flex-col gap-3">
          <Field label="Card number" htmlFor="pay-card-number" hint="Test mode: any valid card number works">
            <Input
              id="pay-card-number"
              inputMode="numeric"
              placeholder="4242 4242 4242 4242"
              value={cardNumber}
              onChange={(event) => setCardNumber(event.target.value)}
              disabled={busy}
            />
          </Field>
          <div className="grid grid-cols-2 gap-3">
            <Field label="Expiry" htmlFor="pay-card-expiry">
              <Input
                id="pay-card-expiry"
                placeholder="MM/YY"
                maxLength={5}
                value={cardExpiry}
                onChange={(event) => setCardExpiry(event.target.value)}
                disabled={busy}
              />
            </Field>
            <Field label="CVV" htmlFor="pay-card-cvv">
              <Input
                id="pay-card-cvv"
                inputMode="numeric"
                maxLength={4}
                placeholder="123"
                value={cardCvv}
                onChange={(event) => setCardCvv(event.target.value)}
                disabled={busy}
              />
            </Field>
          </div>
        </div>
      ) : (
        <Field label="UPI ID" htmlFor="pay-upi" hint="Example: name@bank">
          <Input
            id="pay-upi"
            placeholder="name@bank"
            value={upiId}
            onChange={(event) => setUpiId(event.target.value)}
            disabled={busy}
          />
        </Field>
      )}

      {error && (
        <Alert kind="error" title="Payment failed">
          {error}
        </Alert>
      )}

      <Button type="submit" size="lg" disabled={busy || remaining === 0} className="w-full">
        {busy ? "Processing payment" : `Pay ${formatINR(order.total)}`}
      </Button>
    </form>
  );
}
