import { useCallback, useContext, useEffect, useState } from "react";
import { Link } from "react-router-dom";
import {
  ArrowsClockwise,
  Circle,
  Eye,
  Package,
  PencilSimple,
  Plus,
  Receipt,
  Trash,
  Users,
} from "@phosphor-icons/react";
import axios from "../axios";
import AppContext from "../Context/Context";
import Button from "../ui/Button";
import Alert from "../ui/Alert";
import ConfirmDialog from "../ui/ConfirmDialog";
import EmptyState from "../ui/EmptyState";
import ProductImage from "../ui/ProductImage";
import Skeleton from "../ui/Skeleton";
import StatusLabel, { PaymentLabel } from "../ui/StatusLabel";
import { toast } from "../ui/toast";
import { apiError, formatAddress, formatDate, formatINR } from "../lib/format";
import useDocumentTitle from "../hooks/useDocumentTitle";

const TABS = [
  { id: "products", label: "Products", icon: Package },
  { id: "customers", label: "Customers", icon: Users },
  { id: "orders", label: "Recent orders", icon: Receipt },
];

const AdminDashboard = () => {
  useDocumentTitle("Admin dashboard");
  const { refreshData } = useContext(AppContext);
  const baseUrl = import.meta.env.VITE_BASE_URL;

  const [tab, setTab] = useState("products");
  const [products, setProducts] = useState([]);
  const [customers, setCustomers] = useState([]);
  const [orders, setOrders] = useState([]);
  const [status, setStatus] = useState("loading");
  const [reindexing, setReindexing] = useState(false);
  const [deleteTarget, setDeleteTarget] = useState(null);
  const [deleting, setDeleting] = useState(false);

  const load = useCallback(async () => {
    setStatus("loading");
    try {
      const [productsRes, customersRes, ordersRes] = await Promise.all([
        axios.get(`${baseUrl}/api/products`),
        axios.get(`${baseUrl}/api/admin/customers`),
        axios.get(`${baseUrl}/api/orders`),
      ]);
      setProducts(productsRes.data);
      setCustomers(customersRes.data);
      setOrders(ordersRes.data);
      setStatus("ready");
    } catch {
      setStatus("error");
    }
  }, [baseUrl]);

  useEffect(() => {
    load();
  }, [load]);

  const handleReindex = async () => {
    setReindexing(true);
    try {
      const { data } = await axios.post(`${baseUrl}/api/admin/reindex`);
      toast.success(`Search index rebuilt (${data.products} products, ${data.orders} orders)`);
    } catch (error) {
      toast.error(apiError(error, "Could not rebuild the search index. Please try again."));
    } finally {
      setReindexing(false);
    }
  };

  const handleDeleteProduct = async () => {
    if (!deleteTarget) return;
    setDeleting(true);
    try {
      await axios.delete(`${baseUrl}/api/product/${deleteTarget.id}`);
      setProducts((current) => current.filter((p) => p.id !== deleteTarget.id));
      await refreshData();
      toast.success("Product deleted");
    } catch (error) {
      toast.error(apiError(error, "The product could not be deleted. Products in existing orders cannot be removed."));
    } finally {
      setDeleting(false);
      setDeleteTarget(null);
    }
  };

  const lowStockCount = products.filter((p) => !p.productAvailable || p.stockQuantity <= 5).length;
  const openOrdersCount = orders.filter((o) => ["PLACED", "CONFIRMED"].includes(o.status)).length;
  const paidRevenue = orders
    .filter((o) => o.paymentStatus === "PAID")
    .reduce((sum, o) => sum + Number(o.total || 0), 0);

  return (
    <div className="mx-auto flex max-w-6xl flex-col gap-8 px-4 py-8 md:px-6">
      <header className="flex flex-wrap items-end justify-between gap-4">
        <div className="flex flex-col gap-2">
          <h1 className="heading-3">Admin dashboard</h1>
          <p className="body-6 text-muted">
            Manage products, inspect customer accounts, monitor orders, and maintain AI search.
          </p>
        </div>
        <div className="flex flex-wrap items-center gap-2">
          <Button variant="secondary" size="sm" onClick={handleReindex} disabled={reindexing}>
            <ArrowsClockwise size={16} aria-hidden="true" />
            {reindexing ? "Reindexing" : "Reindex search"}
          </Button>
          <Button as={Link} to="/orders" variant="secondary" size="sm">
            <Receipt size={16} aria-hidden="true" />
            All orders
          </Button>
          <Button as={Link} to="/add_product" size="sm">
            <Plus size={16} aria-hidden="true" />
            Add product
          </Button>
        </div>
      </header>

      {status === "loading" && (
        <div className="flex flex-col gap-6" aria-busy="true">
          <div className="grid gap-4 sm:grid-cols-2 lg:grid-cols-4">
            {[0, 1, 2, 3].map((key) => (
              <Skeleton key={key} className="h-24 w-full rounded-2xl" />
            ))}
          </div>
          <Skeleton className="h-64 w-full rounded-2xl" />
        </div>
      )}

      {status === "error" && (
        <Alert
          kind="error"
          title="Admin data could not be loaded"
          action={
            <Button variant="secondary" size="sm" onClick={load}>
              Try again
            </Button>
          }
        >
          Check that the backend is running and try again.
        </Alert>
      )}

      {status === "ready" && (
        <>
          <section aria-label="Store summary" className="grid gap-4 sm:grid-cols-2 lg:grid-cols-4">
            <div className="rounded-2xl border border-line bg-surface p-6">
              <p className="caption-2 text-subtle">Products</p>
              <p className="heading-4 mt-2">{products.length}</p>
              <p className="caption-2 mt-1 text-muted">
                {lowStockCount === 0 ? "All well stocked" : `${lowStockCount} low or out of stock`}
              </p>
            </div>
            <div className="rounded-2xl border border-line bg-surface p-6">
              <p className="caption-2 text-subtle">Orders</p>
              <p className="heading-4 mt-2">{orders.length}</p>
              <p className="caption-2 mt-1 text-muted">{openOrdersCount} open to process</p>
            </div>
            <div className="rounded-2xl border border-line bg-surface p-6">
              <p className="caption-2 text-subtle">Customers</p>
              <p className="heading-4 mt-2">{customers.length}</p>
              <p className="caption-2 mt-1 text-muted">Registered shopper accounts</p>
            </div>
            <div className="rounded-2xl border border-line bg-surface p-6">
              <p className="caption-2 text-subtle">Paid revenue</p>
              <p className="heading-4 mt-2">{formatINR(paidRevenue)}</p>
              <p className="caption-2 mt-1 text-muted">Confirmed paid orders</p>
            </div>
          </section>

          <div role="tablist" aria-label="Management sections" className="flex flex-wrap gap-2 border-b border-line pb-4">
            {TABS.map((item) => {
              const Icon = item.icon;
              const active = tab === item.id;
              return (
                <Button
                  key={item.id}
                  role="tab"
                  aria-selected={active}
                  variant={active ? "primary" : "ghost"}
                  size="sm"
                  onClick={() => setTab(item.id)}
                >
                  <Icon size={16} aria-hidden="true" />
                  {item.label}
                </Button>
              );
            })}
          </div>

          {tab === "products" && (
            <section aria-label="Products management" className="flex flex-col gap-4">
              {products.length === 0 ? (
                <EmptyState
                  icon={Package}
                  title="No products yet"
                  actions={
                    <Button as={Link} to="/add_product">
                      Add your first product
                    </Button>
                  }
                >
                  Add products to make them visible in the storefront.
                </EmptyState>
              ) : (
                <ul className="flex flex-col gap-3">
                  {products.map((product) => {
                    const soldOut = !product.productAvailable || product.stockQuantity <= 0;
                    const lowStock = !soldOut && product.stockQuantity <= 5;
                    return (
                      <li
                        key={product.id}
                        className="flex flex-wrap items-center gap-4 rounded-2xl border border-line bg-surface p-4"
                      >
                        <ProductImage
                          product={product}
                          alt={product.name}
                          className="size-16 shrink-0 rounded-lg"
                          iconSize={20}
                        />
                        <div className="min-w-0 flex-1">
                          <p className="title-3 truncate">{product.name}</p>
                          <p className="caption-2 text-subtle">
                            {product.brand ? `${product.brand} · ` : ""}
                            {product.category || "Uncategorized"}
                          </p>
                          <p className="caption-2 mt-1 flex items-center gap-2 text-muted">
                            <Circle
                              size={8}
                              weight="fill"
                              className={soldOut ? "text-danger" : lowStock ? "text-warning" : "text-success"}
                              aria-hidden="true"
                            />
                            {soldOut
                              ? "Out of stock"
                              : `${product.stockQuantity} in stock${lowStock ? " (low)" : ""}`}
                          </p>
                        </div>
                        <p className="body-1 shrink-0">{formatINR(product.price)}</p>
                        <div className="flex flex-wrap items-center gap-2">
                          <Button as={Link} to={`/product/${product.id}`} variant="ghost" size="sm">
                            <Eye size={16} aria-hidden="true" />
                            View
                          </Button>
                          <Button as={Link} to={`/product/update/${product.id}`} variant="secondary" size="sm">
                            <PencilSimple size={16} aria-hidden="true" />
                            Edit
                          </Button>
                          <Button variant="danger" size="sm" onClick={() => setDeleteTarget(product)}>
                            <Trash size={16} aria-hidden="true" />
                            Delete
                          </Button>
                        </div>
                      </li>
                    );
                  })}
                </ul>
              )}
            </section>
          )}

          {tab === "customers" && (
            <section aria-label="Customer directory" className="flex flex-col gap-4">
              {customers.length === 0 ? (
                <EmptyState icon={Users} title="No customers yet">
                  Customer accounts appear here after people sign up.
                </EmptyState>
              ) : (
                <ul className="flex flex-col gap-3">
                  {customers.map((customer) => {
                    const address = formatAddress({
                      line1: customer.addressLine1,
                      line2: customer.addressLine2,
                      city: customer.city,
                      state: customer.state,
                      pincode: customer.pincode,
                    });
                    return (
                      <li
                        key={customer.id}
                        className="flex flex-wrap items-start justify-between gap-4 rounded-2xl border border-line bg-surface p-4"
                      >
                        <div className="flex min-w-0 flex-col gap-1">
                          <p className="title-3">{customer.fullName}</p>
                          <p className="body-6 text-muted">{customer.email}</p>
                          {customer.phone && <p className="caption-2 text-subtle">Phone {customer.phone}</p>}
                          {address && <p className="caption-2 text-subtle">{address}</p>}
                          {customer.createdAt && (
                            <p className="caption-2 text-subtle">Joined {formatDate(customer.createdAt)}</p>
                          )}
                        </div>
                        <div className="flex shrink-0 flex-col items-end gap-1">
                          <p className="body-1">{formatINR(customer.totalSpent)}</p>
                          <p className="caption-2 text-subtle">
                            {customer.orderCount} {customer.orderCount === 1 ? "order" : "orders"}
                          </p>
                        </div>
                      </li>
                    );
                  })}
                </ul>
              )}
            </section>
          )}

          {tab === "orders" && (
            <section aria-label="Recent orders" className="flex flex-col gap-4">
              {orders.length === 0 ? (
                <EmptyState icon={Receipt} title="No orders yet">
                  Orders will appear here as customers place them.
                </EmptyState>
              ) : (
                <>
                  <ul className="flex flex-col gap-3">
                    {orders.slice(0, 8).map((order) => (
                      <li
                        key={order.orderId}
                        className="flex flex-wrap items-center justify-between gap-4 rounded-2xl border border-line bg-surface p-4"
                      >
                        <div className="flex min-w-0 flex-col gap-1">
                          <p className="body-1">{order.orderId}</p>
                          <p className="caption-2 text-subtle">
                            {formatDate(order.orderDate)} · {order.customerName}, {order.email}
                          </p>
                        </div>
                        <div className="flex flex-wrap items-center gap-2">
                          <StatusLabel status={order.status} />
                          <PaymentLabel status={order.paymentStatus} />
                          <p className="body-1 ml-2">{formatINR(order.total)}</p>
                        </div>
                      </li>
                    ))}
                  </ul>
                  <div>
                    <Button as={Link} to="/orders" variant="secondary" size="sm">
                      Manage all orders
                    </Button>
                  </div>
                </>
              )}
            </section>
          )}
        </>
      )}

      <ConfirmDialog
        open={Boolean(deleteTarget)}
        title="Delete this product?"
        message={`${deleteTarget?.name ?? ""} will be removed from the store. This cannot be undone.`}
        confirmLabel="Delete product"
        cancelLabel="Keep product"
        danger
        busy={deleting}
        onConfirm={handleDeleteProduct}
        onCancel={() => setDeleteTarget(null)}
      />
    </div>
  );
};

export default AdminDashboard;
