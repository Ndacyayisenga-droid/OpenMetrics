import { useId } from "react";

/** Circular progress ring with a centred percentage label. */
export function UsageRing({ value, label }: { value: number; label: string }) {
  const id = useId().replace(/:/g, "");
  const r = 52;
  const c = 2 * Math.PI * r;
  const pct = Math.min(Math.max(value, 0), 1);

  return (
    <div className="relative size-36 shrink-0" role="img" aria-label={label}>
      <svg viewBox="0 0 128 128" className="size-full -rotate-90">
        <defs>
          <linearGradient id={`ring-${id}`} x1="0" y1="0" x2="1" y2="1">
            <stop offset="0" stopColor="#6366f1" />
            <stop offset="1" stopColor="#a855f7" />
          </linearGradient>
        </defs>
        <circle cx="64" cy="64" r={r} fill="none" stroke="var(--muted)" strokeWidth="9" />
        <circle
          cx="64"
          cy="64"
          r={r}
          fill="none"
          stroke={`url(#ring-${id})`}
          strokeWidth="9"
          strokeLinecap="round"
          strokeDasharray={`${c * pct} ${c}`}
        />
      </svg>
      <span className="absolute inset-0 grid place-items-center text-2xl font-normal tabular-nums">
        {Math.round(pct * 100)}%
      </span>
    </div>
  );
}
