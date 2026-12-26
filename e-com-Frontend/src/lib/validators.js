export const EMAIL_RE = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;
export const PHONE_RE = /^[6-9][0-9]{9}$/;
export const PINCODE_RE = /^[1-9][0-9]{5}$/;

export const INDIAN_STATES = [
  "Andhra Pradesh",
  "Arunachal Pradesh",
  "Assam",
  "Bihar",
  "Chhattisgarh",
  "Delhi",
  "Goa",
  "Gujarat",
  "Haryana",
  "Himachal Pradesh",
  "Jammu and Kashmir",
  "Jharkhand",
  "Karnataka",
  "Kerala",
  "Ladakh",
  "Madhya Pradesh",
  "Maharashtra",
  "Manipur",
  "Meghalaya",
  "Mizoram",
  "Nagaland",
  "Odisha",
  "Puducherry",
  "Punjab",
  "Rajasthan",
  "Sikkim",
  "Tamil Nadu",
  "Telangana",
  "Tripura",
  "Uttar Pradesh",
  "Uttarakhand",
  "West Bengal",
];

export function validateAddress(form, { required = false } = {}) {
  const errors = {};
  const phone = (form.phone || "").trim();
  const pincode = (form.pincode || "").trim();
  const line1 = (form.addressLine1 || "").trim();
  const city = (form.city || "").trim();
  const state = (form.state || "").trim();

  if (required && !phone) errors.phone = "Enter your 10 digit mobile number";
  else if (phone && !PHONE_RE.test(phone)) errors.phone = "Enter a valid 10 digit mobile number";

  if (required && !line1) errors.addressLine1 = "Enter your address";
  if (required && !city) errors.city = "Enter your city";
  if (required && !state) errors.state = "Choose a state";

  if (required && !pincode) errors.pincode = "Enter your 6 digit pincode";
  else if (pincode && !PINCODE_RE.test(pincode)) errors.pincode = "Enter a valid 6 digit pincode";

  return errors;
}
