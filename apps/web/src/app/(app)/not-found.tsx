import { NotFoundContent } from "@/app/not-found";

export { metadata } from "@/app/not-found";

/** 404 for `notFound()` in a dashboard page: inside the dashboard layout, which has the `<main>`. */
export default function AppNotFound() {
  return <NotFoundContent />;
}
