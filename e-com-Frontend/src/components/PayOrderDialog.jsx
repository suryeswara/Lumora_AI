import Dialog from "../ui/Dialog";
import PaymentStep from "./PaymentStep";
import { toast } from "../ui/toast";

export default function PayOrderDialog({ order, onClose, onPaid }) {
  if (!order) return null;

  return (
    <Dialog
      open={Boolean(order)}
      onClose={onClose}
      size="sm"
      title={`Pay for ${order.orderId}`}
      description="Complete payment before the window closes to keep your order reserved."
    >
      <PaymentStep
        order={order}
        onPaid={() => {
          toast.success(`Payment received for ${order.orderId}`);
          onPaid?.();
          onClose?.();
        }}
      />
    </Dialog>
  );
}
