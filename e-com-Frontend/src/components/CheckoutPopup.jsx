import { useContext, useEffect, useState } from "react";
import { Link } from "react-router-dom";
import { CheckCircle } from "@phosphor-icons/react";
import axios from "../axios";
import AppContext from "../Context/Context";
import AuthContext from "../Context/AuthContext";
import Dialog from "../ui/Dialog";
import Button from "../ui/Button";
import Alert from "../ui/Alert";
import { Field, Input, Select } from "../ui/Field";
import PaymentStep from "./PaymentStep";
import { apiError, formatINR } from "../lib/format";
import { EMAIL_RE, INDIAN_STATES, validateAddress } from "../lib/validators";

// Three steps in one dialog: delivery details, payment, receipt.
//  1. Details: filled in from the saved profile. Submitting places the order, which reserves the stock.
//  2. Payment: the customer has a limited time to pay (shown as a countdown).
//  3. Receipt.
function CheckoutForm({ open, onClose, items, total }) {
  const { clearCart, refreshData } = useContext(AppContext);
  const { user, updateUser } = useContext(AuthContext);
  const baseUrl = import.meta.env.VITE_BASE_URL;

  const [step, setStep] = useState("details");
  const [form, setForm] = useState({
    name: user?.fullName || "",
    email: user?.email || "",
    phone: "",
    addressLine1: "",
    addressLine2: "",
    city: "",
    state: "",
    pincode: "",
  });
  const [errors, setErrors] = useState({});
  const [submitError, setSubmitError] = useState("");
  const [busy, setBusy] = useState(false);
  const [order, setOrder] = useState(null);
  const [receipt, setReceipt] = useState(null);
  const [saveToProfile, setSaveToProfile] = useState(false);
  const [prefilled, setPrefilled] = useState(false);

  // Fill the form from the saved profile, without overwriting anything already typed.
  useEffect(() => {
    let cancelled = false;
    axios
      .get(`${baseUrl}/api/profile`)
      .then(({ data }) => {
        if (cancelled) return;
        const hasAddress = Boolean(data.addressLine1 && data.pincode);
        setForm((current) => ({
          ...current,
          phone: current.phone || data.phone || "",
          addressLine1: current.addressLine1 || data.addressLine1 || "",
          addressLine2: current.addressLine2 || data.addressLine2 || "",
          city: current.city || data.city || "",
          state: current.state || data.state || "",
          pincode: current.pincode || data.pincode || "",
        }));
        setPrefilled(hasAddress);
        setSaveToProfile(!hasAddress);   // offer to save when there is nothing saved yet
      })
      .catch(() => {
        /* checkout still works without the profile */
      });
    return () => {
      cancelled = true;
    };
  }, [baseUrl]);

  const handleChange = (event) => {
    setForm({ ...form, [event.target.name]: event.target.value });
    setErrors({ ...errors, [event.target.name]: undefined });
    setSubmitError("");
  };

  const validate = () => {
    const next = validateAddress(form, { required: true });
    if (!form.name.trim()) next.name = "Enter your name";
    if (!EMAIL_RE.test(form.email.trim())) next.email = "Enter a valid email";
    setErrors(next);
    return Object.keys(next).length === 0;
  };

  const handlePlaceOrder = async (event) => {
    event.preventDefault();
    if (!validate()) return;
    setBusy(true);
    setSubmitError("");
    try {
      const { data } = await axios.post(`${baseUrl}/api/orders/place`, {
        customerName: form.name.trim(),
        email: form.email.trim(),
        phone: form.phone.trim(),
        addressLine1: form.addressLine1.trim(),
        addressLine2: form.addressLine2.trim(),
        city: form.city.trim(),
        state: form.state,
        pincode: form.pincode.trim(),
        items: items.map((item) => ({ productId: item.id, quantity: item.quantity })),
      });
      setOrder(data);
      setStep("payment");
      clearCart();     // the stock is reserved now
      refreshData();

      if (saveToProfile) {
        // Saved in the background: a failure here must never get in the way of paying
        axios
          .put(`${baseUrl}/api/profile`, {
            fullName: form.name.trim(),
            phone: form.phone.trim(),
            addressLine1: form.addressLine1.trim(),
            addressLine2: form.addressLine2.trim(),
            city: form.city.trim(),
            state: form.state,
            pincode: form.pincode.trim(),
          })
          .then(({ data: saved }) => updateUser({ fullName: saved.fullName }))
          .catch(() => {});
      }
    } catch (error) {
      const fields = error.response?.data?.fields;
      if (fields) {
        setErrors({
          name: fields.customerName, email: fields.email, phone: fields.phone, addressLine1: fields.addressLine1,
          city: fields.city, state: fields.state, pincode: fields.pincode,
        });
      }
      // For example: "Insufficient stock for Laptop (available: 1, requested: 3)"
      setSubmitError(apiError(error, "The order could not be placed. Please try again."));
    } finally {
      setBusy(false);
    }
  };

  const text = (name, label, props = {}) => (
    <Field label={label} htmlFor={`checkout-${name}`} error={errors[name]} optional={props.optional} hint={props.hint} className={props.className}>
      <Input
        id={`checkout-${name}`}
        name={name}
        value={form[name]}
        onChange={handleChange}
        invalid={Boolean(errors[name])}
        disabled={busy}
        {...props.input}
      />
    </Field>
  );

  if (step === "done") {
    return (
      <Dialog
        open={open}
        onClose={onClose}
        size="sm"
        title="Order placed and paid"
        footer={
          <>
            <Button variant="secondary" onClick={onClose}>
              Keep shopping
            </Button>
            <Button as={Link} to="/orders" onClick={onClose} data-autofocus>
              View my orders
            </Button>
          </>
        }
      >
        <div className="flex flex-col items-center gap-3 py-4 text-center">
          <CheckCircle size={48} weight="fill" className="text-success" aria-hidden="true" />
          <p className="body-3 text-muted">
            Thank you. Order <span className="body-1 text-fg">{order.orderId}</span> is paid
            {receipt?.paymentId ? ` (payment ${receipt.paymentId})` : ""}. The store will confirm it and send you an
            expected delivery date, which you will see in My orders.
          </p>
        </div>
      </Dialog>
    );
  }

  if (step === "payment") {
    return (
      <Dialog
        open={open}
        onClose={onClose}
        size="sm"
        title="Pay for your order"
        description="Your order is placed. If you close this window you can pay later from My orders, before the time runs out."
      >
        <PaymentStep
          order={order}
          onPaid={(payment) => {
            setReceipt(payment);
            setStep("done");
          }}
        />
      </Dialog>
    );
  }

  return (
    <Dialog
      open={open}
      onClose={busy ? undefined : onClose}
      dismissible={!busy}
      size="lg"
      title="Delivery details"
      description="Where should we send your order? Next you will pay for it."
      footer={
        <>
          <Button variant="secondary" onClick={onClose} disabled={busy}>
            Back to cart
          </Button>
          <Button type="submit" form="checkout-form" disabled={busy}>
            {busy ? "Placing order" : `Continue to payment, ${formatINR(total)}`}
          </Button>
        </>
      }
    >
      <form id="checkout-form" onSubmit={handlePlaceOrder} noValidate className="flex flex-col gap-4">
        {prefilled && (
          <p className="caption-1 text-muted">Filled in from your saved profile. Change anything you need to.</p>
        )}

        <div className="grid gap-4 sm:grid-cols-2">
          {text("name", "Full name", { input: { autoComplete: "name", "data-autofocus": true } })}
          {text("email", "Email", { input: { type: "email", autoComplete: "email" } })}
        </div>
        {text("phone", "Mobile number", {
          input: { type: "tel", inputMode: "numeric", autoComplete: "tel-national", maxLength: 10, placeholder: "10 digit number" },
        })}
        {text("addressLine1", "Address", { input: { autoComplete: "address-line1" } })}
        {text("addressLine2", "Apartment, landmark or area", { optional: true, input: { autoComplete: "address-line2" } })}
        <div className="grid gap-4 sm:grid-cols-3">
          {text("city", "City", { input: { autoComplete: "address-level2" } })}
          <Field label="State" htmlFor="checkout-state" error={errors.state}>
            <Select
              id="checkout-state"
              name="state"
              value={form.state}
              onChange={handleChange}
              invalid={Boolean(errors.state)}
              disabled={busy}
              autoComplete="address-level1"
            >
              <option value="">Choose a state</option>
              {INDIAN_STATES.map((state) => (
                <option key={state} value={state}>
                  {state}
                </option>
              ))}
            </Select>
          </Field>
          {text("pincode", "Pincode", { input: { inputMode: "numeric", autoComplete: "postal-code", maxLength: 6 } })}
        </div>

        <label htmlFor="save-profile" className="flex items-start gap-3">
          <input
            id="save-profile"
            type="checkbox"
            checked={saveToProfile}
            onChange={(event) => setSaveToProfile(event.target.checked)}
            disabled={busy}
            className="mt-1 size-5 accent-fg"
          />
          <span className="body-5">Save these details to my profile for next time</span>
        </label>

        <ul className="flex flex-col gap-2 rounded-xl border border-line bg-raised p-4">
          {items.map((item) => (
            <li key={item.id} className="body-6 flex justify-between gap-4">
              <span className="min-w-0 truncate text-muted">
                {item.name} × {item.quantity}
              </span>
              <span className="shrink-0">{formatINR(Number(item.price) * item.quantity)}</span>
            </li>
          ))}
        </ul>

        {submitError && (
          <Alert kind="error" title="The order was not placed">
            {submitError}
          </Alert>
        )}
      </form>
    </Dialog>
  );
}

// Remount the form each time the dialog opens so it always starts clean.
export default function CheckoutPopup(props) {
  if (!props.open) return null;
  return <CheckoutForm {...props} />;
}
