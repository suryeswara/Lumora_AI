import { useContext, useEffect, useState } from "react";
import { Link } from "react-router-dom";
import { CaretDown, CreditCard, MapPin, Receipt, Truck } from "@phosphor-icons/react";
import axios from "../axios";
import AuthContext from "../Context/AuthContext";
import Button from "../ui/Button";
import Alert from "../ui/Alert";
import ConfirmDialog from "../ui/ConfirmDialog";
import EmptyState from "../ui/EmptyState";
import Skeleton from "../ui/Skeleton";
import StatusLabel, { PaymentLabel } from "../ui/StatusLabel";
import { toast } from "../ui/toast";
import DeliveryDateForm from "./DeliveryDateForm";
import PayOrderDialog from "./PayOrderDialog";
import useNow from "../hooks/useNow";
import useDocumentTitle from "../hooks/useDocumentTitle";
import { apiError, formatAddress, formatDate, formatINR } from "../lib/format";

// Mirrors the backend state machine (OrderStatus.canTransitionTo). The server enforces it.
const NEXT_STATUS = { PLACED: "CONFIRMED", CONFIRMED: "SHIPPED", SHIPPED: "DELIVERED" };
const CANCELLABLE = ["PLACED", "CONFIRMED"];
const OPEN = ["PLACED", "CONFIRMED", "SHIPPED"];
const LABELS = { CONFIRMED: "confirmed", SHIPPED: "shipped", DELIVERED: "delivered" };

const Order = () => {
  const { isAdmin } = useContext(AuthContext);
  useDocumentTitle(isAdmin ? "All orders" : "My orders");
  const baseUrl = import.meta.env.VITE_BASE_URL;
  const now = useNow(30000);

  const [orders, setOrders] = useState([]);
  const [status, setStatus] = useState("loading");
  const [expanded, setExpanded] = useState(null);
  const [busy, setBusy] = useState(null);
  const [cancelTarget, setCancelTarget] = useState(null);
  const [payTarget, setPayTarget] = useState(null);

  const load = () => {
    setStatus("loading");
    axios
      .get(`${baseUrl}/api/orders`)
      .then(({ data }) => {
        setOrders(data);
        setStatus("ready");
      })
      .catch(() => setStatus("error"));
  };

  useEffect(load, [baseUrl]); // eslint-disable-line react-hooks/exhaustive-deps

  const replaceOrder = (updated) =>
    setOrders((current) => current.map((order) => (order.orderId === updated.orderId ? updated : order)));

  const runAction = async (orderId, request, success) => {
    setBusy(orderId);
    try {
      const { data } = await request();
      replaceOrder(data);
      toast.success(success);
    } catch (error) {
      toast.error(apiError(error, "That did not work. Please try again."));
    } finally {
      setBusy(null);
      setCancelTarget(null);
    }
  };

  const minutesLeft = (order) =>
    order.paymentDeadline ? Math.max(0, Math.ceil((new Date(order.paymentDeadline).getTime() - now) / 60000)) : null;

  return (
    <div className="mx-auto flex max-w-4xl flex-col gap-8 px-4 py-8 md:px-6">
      <header className="flex flex-col gap-2">
        <h1 className="heading-3">{isAdmin ? "All orders" : "My orders"}</h1>
        <p className="body-6 text-muted">
          {isAdmin
            ? "Confirm paid orders, send delivery dates and move orders along as they ship."
            : "Pay for an order, follow it, or cancel it before it ships."}
        </p>
      </header>

      {status === "loading" && (
        <div className="flex flex-col gap-4" aria-busy="true">
          {[0, 1, 2].map((key) => (
            <Skeleton key={key} className="h-28 w-full rounded-2xl" />
          ))}
        </div>
      )}

      {status === "error" && (
        <Alert
          kind="error"
          title="Orders could not be loaded"
          action={
            <Button variant="secondary" size="sm" onClick={load}>
              Try again
            </Button>
          }
        >
          Check your connection and try again.
        </Alert>
      )}

      {status === "ready" && orders.length === 0 && (
        <EmptyState
          icon={Receipt}
          title={isAdmin ? "No orders yet" : "You have not placed an order yet"}
          actions={
            <Button as={Link} to="/">
              Browse products
            </Button>
          }
        >
          {isAdmin ? "Orders will appear here as customers place them." : "When you do, it will show up here."}
        </EmptyState>
      )}

      {status === "ready" && orders.length > 0 && (
        <ul className="flex flex-col gap-4">
          {orders.map((order) => {
            const open = expanded === order.orderId;
            const next = NEXT_STATUS[order.status];
            const working = busy === order.orderId;
            const unpaid = order.status === "PLACED" && order.paymentStatus === "PENDING";
            const waitingForPayment = order.paymentStatus === "PENDING";
            const left = minutesLeft(order);
            const isOpenOrder = OPEN.includes(order.status);

            return (
              <li key={order.orderId} className="rounded-2xl border border-line bg-surface p-2">
                <div className="flex flex-wrap items-start justify-between gap-4 p-4">
                  <div className="flex min-w-0 flex-col gap-1">
                    <p className="body-1">{order.orderId}</p>
                    <p className="caption-2 text-subtle">
                      {formatDate(order.orderDate)}
                      {isAdmin && ` · ${order.customerName}, ${order.email}`}
                    </p>
                  </div>
                  <div className="flex flex-wrap items-center gap-2">
                    <StatusLabel status={order.status} />
                    <PaymentLabel status={order.paymentStatus} />
                    <p className="body-1 ml-2">{formatINR(order.total)}</p>
                  </div>
                </div>

                {/* One line that answers "what happens next?" */}
                {unpaid && !isAdmin && (
                  <p className="caption-1 flex items-center gap-2 px-4 pb-3 text-warning">
                    <CreditCard size={16} aria-hidden="true" />
                    {left > 0
                      ? `Pay within ${left} ${left === 1 ? "minute" : "minutes"} or the order is cancelled and the items go back on sale.`
                      : "The payment window has closed. This order will be cancelled shortly."}
                  </p>
                )}
                {isOpenOrder && !unpaid && (
                  <p className="caption-1 flex items-center gap-2 px-4 pb-3 text-muted">
                    <Truck size={16} aria-hidden="true" />
                    {order.expectedDeliveryDate
                      ? `Expected delivery ${formatDate(order.expectedDeliveryDate)}`
                      : isAdmin
                        ? "No delivery date sent yet"
                        : "The store will send you an expected delivery date soon"}
                  </p>
                )}

                <div className="flex flex-wrap items-center gap-2 px-4 pb-4">
                  <Button
                    variant="secondary"
                    size="sm"
                    aria-expanded={open}
                    onClick={() => setExpanded(open ? null : order.orderId)}
                  >
                    {open ? "Hide details" : "View details"}
                    <CaretDown
                      size={16}
                      aria-hidden="true"
                      className={`transition-transform duration-500 ease-brand ${open ? "rotate-180" : ""}`}
                    />
                  </Button>
                  {unpaid && !isAdmin && (
                    <Button size="sm" onClick={() => setPayTarget(order)}>
                      <CreditCard size={16} aria-hidden="true" />
                      Pay now
                    </Button>
                  )}
                  {isAdmin && next && (
                    <Button
                      size="sm"
                      disabled={working || (next === "CONFIRMED" && waitingForPayment)}
                      onClick={() =>
                        runAction(
                          order.orderId,
                          () => axios.patch(`${baseUrl}/api/orders/${order.orderId}/status`, { status: next }),
                          `Order marked as ${LABELS[next]}`
                        )
                      }
                    >
                      {working ? "Updating" : `Mark as ${LABELS[next]}`}
                    </Button>
                  )}
                  {isAdmin && next === "CONFIRMED" && waitingForPayment && (
                    <span className="caption-2 text-subtle">Waiting for payment</span>
                  )}
                  {CANCELLABLE.includes(order.status) && (
                    <Button variant="danger" size="sm" disabled={working} onClick={() => setCancelTarget(order)}>
                      Cancel order
                    </Button>
                  )}
                </div>

                {open && (
                  <div className="animate-fade-in mx-2 mb-2 flex flex-col gap-4 rounded-xl bg-raised p-4">
                    <ul className="flex flex-col gap-2">
                      {order.items.map((item, index) => (
                        <li key={index} className="body-6 flex justify-between gap-4">
                          <span className="min-w-0 truncate text-muted">
                            {item.productName} × {item.quantity}
                          </span>
                          <span className="shrink-0">{formatINR(item.totalPrice)}</span>
                        </li>
                      ))}
                    </ul>

                    {order.paymentMethod && (
                      <p className="caption-2 text-subtle">
                        Paid by {order.paymentMethod === "UPI" ? "UPI" : "card"}, reference {order.paymentReference}
                      </p>
                    )}

                    {isAdmin && isOpenOrder ? (
                      <DeliveryDateForm order={order} onUpdated={replaceOrder} />
                    ) : (
                      order.shipping && (
                        <p className="body-6 flex items-start gap-2 text-muted">
                          <MapPin size={16} className="mt-1 shrink-0" aria-hidden="true" />
                          <span>
                            Delivering to {formatAddress(order.shipping)}
                            <span className="caption-2 block text-subtle">Phone {order.shipping.phone}</span>
                          </span>
                        </p>
                      )
                    )}
                  </div>
                )}
              </li>
            );
          })}
        </ul>
      )}

      <PayOrderDialog
        key={payTarget?.orderId}
        order={payTarget}
        onClose={() => setPayTarget(null)}
        onPaid={load}
        onStale={load}
      />

      <ConfirmDialog
        open={Boolean(cancelTarget)}
        title="Cancel this order?"
        message={
          cancelTarget?.paymentStatus === "PAID"
            ? `Order ${cancelTarget.orderId} will be cancelled, the payment will be refunded and its items will go back into stock.`
            : `Order ${cancelTarget?.orderId ?? ""} will be cancelled and its items will go back into stock.`
        }
        confirmLabel="Cancel order"
        danger
        busy={Boolean(cancelTarget) && busy === cancelTarget.orderId}
        onCancel={() => setCancelTarget(null)}
        onConfirm={() =>
          runAction(
            cancelTarget.orderId,
            () => axios.post(`${baseUrl}/api/orders/${cancelTarget.orderId}/cancel`),
            cancelTarget.paymentStatus === "PAID" ? "Order cancelled and payment refunded" : "Order cancelled"
          )
        }
      />
    </div>
  );
};

export default Order;
