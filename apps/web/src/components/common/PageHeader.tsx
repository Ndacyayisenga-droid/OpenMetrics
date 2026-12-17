import type { ReactNode } from "react";

interface PageHeaderProps {
  title: string;
  subtitle: string;
  actions?: ReactNode;
}

export function PageHeader({ title, subtitle, actions }: PageHeaderProps) {
  return (
    <section className="flex flex-wrap items-end justify-between gap-4">
      <div>
        <h1 className="text-[28px] leading-tight font-medium tracking-[-0.01em] compact:text-2xl">
          {title}
        </h1>
        <p className="mt-1.5 text-[15px] text-muted-foreground">{subtitle}</p>
      </div>
      {actions && <div className="flex flex-wrap items-center gap-x-4 gap-y-2">{actions}</div>}
    </section>
  );
}

/** Standard page container for non-dashboard pages. */
export function PageShell({ children }: { children: ReactNode }) {
  return <div className="flex w-full flex-col gap-7 px-6 pt-8 pb-12 lg:px-10">{children}</div>;
}
