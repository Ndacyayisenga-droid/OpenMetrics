import { useId } from "react";

export function Logo({ className }: { className?: string }) {
  const id = useId();
  return (
    <svg viewBox="0 0 32 32" className={className} aria-hidden>
      <defs>
        <linearGradient id={id} x1="0" y1="1" x2="1" y2="0">
          <stop offset="0" stopColor="#6366f1" />
          <stop offset="1" stopColor="#a855f7" />
        </linearGradient>
      </defs>
      <rect x="3" y="18" width="7" height="11" rx="1.5" fill={`url(#${id})`} opacity="0.75" />
      <rect x="12.5" y="11" width="7" height="18" rx="1.5" fill={`url(#${id})`} opacity="0.9" />
      <rect x="22" y="3" width="7" height="26" rx="1.5" fill={`url(#${id})`} />
    </svg>
  );
}
