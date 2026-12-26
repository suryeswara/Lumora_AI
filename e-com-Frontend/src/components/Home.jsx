import { useContext, useMemo } from "react";
import AppContext from "../Context/Context";
import useDocumentTitle from "../hooks/useDocumentTitle";
import Hero from "./home/Hero";
import Catalog from "./home/Catalog";
import { Benefits, Faq, FinalCta, HowItWorks, ProblemSolution, Tagline } from "./home/Sections";

const Home = () => {
  useDocumentTitle();
  const { data, isLoading, isError } = useContext(AppContext);

  const categories = useMemo(
    () => [...new Set(data.map((product) => product.category).filter(Boolean))].sort(),
    [data]
  );

  return (
    <>
      <Hero loading={isLoading && !isError} productCount={data.length} categoryCount={categories.length} />
      <Catalog categories={categories} />
      <ProblemSolution />
      <Benefits />
      <Tagline />
      <HowItWorks />
      <Faq />
      <FinalCta />
    </>
  );
};

export default Home;
