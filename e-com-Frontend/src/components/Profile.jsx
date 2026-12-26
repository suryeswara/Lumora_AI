import { useContext, useEffect, useState } from "react";
import axios from "../axios";
import AuthContext from "../Context/AuthContext";
import Button from "../ui/Button";
import Alert from "../ui/Alert";
import { Field, Input, Select } from "../ui/Field";
import Skeleton from "../ui/Skeleton";
import { toast } from "../ui/toast";
import { apiError } from "../lib/format";
import { INDIAN_STATES, validateAddress } from "../lib/validators";
import useDocumentTitle from "../hooks/useDocumentTitle";

export default function Profile() {
  useDocumentTitle("Profile");
  const { updateUser } = useContext(AuthContext);
  const baseUrl = import.meta.env.VITE_BASE_URL;

  const [form, setForm] = useState({
    fullName: "",
    email: "",
    phone: "",
    addressLine1: "",
    addressLine2: "",
    city: "",
    state: "",
    pincode: "",
  });
  const [errors, setErrors] = useState({});
  const [status, setStatus] = useState("loading");
  const [saving, setSaving] = useState(false);

  useEffect(() => {
    let cancelled = false;
    axios
      .get(`${baseUrl}/api/profile`)
      .then(({ data }) => {
        if (cancelled) return;
        setForm({
          fullName: data.fullName || "",
          email: data.email || "",
          phone: data.phone || "",
          addressLine1: data.addressLine1 || "",
          addressLine2: data.addressLine2 || "",
          city: data.city || "",
          state: data.state || "",
          pincode: data.pincode || "",
        });
        setStatus("ready");
      })
      .catch(() => {
        if (!cancelled) setStatus("error");
      });
    return () => {
      cancelled = true;
    };
  }, [baseUrl]);

  const handleChange = (event) => {
    setForm({ ...form, [event.target.name]: event.target.value });
    setErrors({ ...errors, [event.target.name]: undefined });
  };

  const handleSave = async (event) => {
    event.preventDefault();
    const next = validateAddress(form);
    if (!form.fullName.trim()) next.fullName = "Enter your full name";
    setErrors(next);
    if (Object.keys(next).length > 0) return;

    setSaving(true);
    try {
      const { data } = await axios.put(`${baseUrl}/api/profile`, {
        fullName: form.fullName.trim(),
        phone: form.phone.trim(),
        addressLine1: form.addressLine1.trim(),
        addressLine2: form.addressLine2.trim(),
        city: form.city.trim(),
        state: form.state,
        pincode: form.pincode.trim(),
      });
      updateUser({ fullName: data.fullName });
      toast.success("Profile saved");
    } catch (error) {
      toast.error(apiError(error, "Could not save your profile. Please try again."));
    } finally {
      setSaving(false);
    }
  };

  if (status === "loading") {
    return (
      <div className="mx-auto flex max-w-2xl flex-col gap-6 px-4 py-8 md:px-6" aria-busy="true">
        <Skeleton className="h-10 w-40" />
        <Skeleton className="h-80 w-full rounded-2xl" />
      </div>
    );
  }

  if (status === "error") {
    return (
      <div className="mx-auto max-w-2xl px-4 py-8 md:px-6">
        <Alert kind="error" title="Could not load your profile">
          Check your connection and refresh the page.
        </Alert>
      </div>
    );
  }

  return (
    <div className="mx-auto flex max-w-2xl flex-col gap-8 px-4 py-8 md:px-6">
      <header className="flex flex-col gap-2">
        <h1 className="heading-3">Profile</h1>
        <p className="body-6 text-muted">Save your delivery details once so checkout fills them in automatically.</p>
      </header>

      <form onSubmit={handleSave} noValidate className="flex flex-col gap-4 rounded-2xl border border-line bg-surface p-6">
        <div className="grid gap-4 sm:grid-cols-2">
          <Field label="Full name" htmlFor="profile-name" error={errors.fullName}>
            <Input
              id="profile-name"
              name="fullName"
              value={form.fullName}
              onChange={handleChange}
              invalid={Boolean(errors.fullName)}
              disabled={saving}
            />
          </Field>
          <Field label="Email" htmlFor="profile-email">
            <Input id="profile-email" name="email" value={form.email} disabled />
          </Field>
        </div>

        <Field label="Mobile number" htmlFor="profile-phone" error={errors.phone} optional>
          <Input
            id="profile-phone"
            name="phone"
            inputMode="numeric"
            maxLength={10}
            placeholder="10 digit number"
            value={form.phone}
            onChange={handleChange}
            invalid={Boolean(errors.phone)}
            disabled={saving}
          />
        </Field>

        <Field label="Address" htmlFor="profile-line1" error={errors.addressLine1} optional>
          <Input
            id="profile-line1"
            name="addressLine1"
            value={form.addressLine1}
            onChange={handleChange}
            disabled={saving}
          />
        </Field>

        <Field label="Apartment, landmark or area" htmlFor="profile-line2" optional>
          <Input
            id="profile-line2"
            name="addressLine2"
            value={form.addressLine2}
            onChange={handleChange}
            disabled={saving}
          />
        </Field>

        <div className="grid gap-4 sm:grid-cols-3">
          <Field label="City" htmlFor="profile-city" optional>
            <Input id="profile-city" name="city" value={form.city} onChange={handleChange} disabled={saving} />
          </Field>
          <Field label="State" htmlFor="profile-state" optional>
            <Select id="profile-state" name="state" value={form.state} onChange={handleChange} disabled={saving}>
              <option value="">Choose a state</option>
              {INDIAN_STATES.map((state) => (
                <option key={state} value={state}>
                  {state}
                </option>
              ))}
            </Select>
          </Field>
          <Field label="Pincode" htmlFor="profile-pincode" error={errors.pincode} optional>
            <Input
              id="profile-pincode"
              name="pincode"
              inputMode="numeric"
              maxLength={6}
              value={form.pincode}
              onChange={handleChange}
              invalid={Boolean(errors.pincode)}
              disabled={saving}
            />
          </Field>
        </div>

        <div className="pt-2">
          <Button type="submit" disabled={saving}>
            {saving ? "Saving" : "Save profile"}
          </Button>
        </div>
      </form>
    </div>
  );
}
