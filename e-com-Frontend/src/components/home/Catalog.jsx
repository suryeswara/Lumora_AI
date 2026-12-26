import { useContext, useMemo, useState } from "react";
import { Storefront } from "@phosphor-icons/react";
import AppContext from "../../Context/Context";
import ProductCard from "../ProductCard";
import Alert from "../../ui/Alert";
import Button from "../../ui/Button";
import EmptyState from "../../ui/EmptyState";
import { ProductCardSkeleton } from "../../ui/Skeleton";

export default function Catalog({ categories = [] }) {
  const { data, isLoading, isError, refreshData } = useContext(AppContext);
  const [selected, setSelected] = useState("All");

  const filtered = useMemo(() => {
    if (selected === "All") return data;
    return data.filter((product) => product.category === selected);
  }, [data, selected]);

  return (
    <section id="catalog" aria-labelledby="catalog-title" className="mx-auto flex max-w-6xl flex-col gap-8 px-4 py-16 md:px-6">
      <div className="flex flex-wrap items-end justify-between gap-4">
        <div className="flex flex-col gap-2">
          <h2 id="catalog-title" className="heading-3">
            The collection
          </h2>
          <p className="body-6 text-muted">Browse every item in the store, or filter by category.</p>
        </div>

        {categories.length > 0 && (
          <div role="group" aria-label="Filter by category" className="flex flex-wrap gap-2">
            {["All", ...categories].map((category) => (
              <Button
                key={category}
                size="sm"
                variant={selected === category ? "primary" : "secondary"}
                aria-pressed={selected === category}
                onClick={() => setSelected(category)}
              >
                {category}
              </Button>
            ))}
          </div>
        )}
      </div>

      {isLoading && (
        <div className="grid grid-cols-2 gap-4 md:grid-cols-3 lg:grid-cols-4" aria-busy="true">
          {Array.from({ length: 8 }, (_, index) => (
            <ProductCardSkeleton key={index} />
          ))}
        </div>
      )}

      {!isLoading && isError && (
        <Alert
          kind="error"
          title="Could not load products"
          action={
            <Button variant="secondary" size="sm" onClick={refreshData}>
              Try again
            </Button>
          }
        >
          {isError}
        </Alert>
      )}

      {!isLoading && !isError && filtered.length === 0 && (
        <EmptyState
          icon={Storefront}
          title={selected === "All" ? "No products yet" : `No products in ${selected}`}
          actions={
            selected !== "All" ? (
              <Button variant="secondary" onClick={() => setSelected("All")}>
                Show all products
              </Button>
            ) : null
          }
        >
          {selected === "All"
            ? "Products added in the admin dashboard will appear here."
            : "Try selecting another category."}
        </EmptyState>
      )}

      {!isLoading && !isError && filtered.length > 0 && (
        <ul className="grid grid-cols-2 gap-4 md:grid-cols-3 lg:grid-cols-4">
          {filtered.map((product) => (
            <li key={product.id}>
              <ProductCard product={product} />
            </li>
          ))}
        </ul>
      )}
    </section>
  );
}
