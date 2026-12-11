import { useId } from "react";

/** Stylised thumbnail of a website (hero image with mountains). Decorative unless labelled. */
export function SitePreview({ label, className }: { label: string; className?: string }) {
  const id = useId().replace(/:/g, "");
  return (
    <svg viewBox="0 0 240 150" className={className} role="img" aria-label={label}>
      <defs>
        <linearGradient id={`sky-${id}`} x1="0" y1="0" x2="0" y2="1">
          <stop offset="0" stopColor="#c7d2fe" />
          <stop offset="0.6" stopColor="#e0e7ff" />
          <stop offset="1" stopColor="#f5f3ff" />
        </linearGradient>
        <linearGradient id={`far-${id}`} x1="0" y1="0" x2="0" y2="1">
          <stop offset="0" stopColor="#94a3b8" />
          <stop offset="1" stopColor="#cbd5e1" />
        </linearGradient>
        <linearGradient id={`near-${id}`} x1="0" y1="0" x2="0" y2="1">
          <stop offset="0" stopColor="#475569" />
          <stop offset="1" stopColor="#334155" />
        </linearGradient>
      </defs>
      <rect width="240" height="150" fill={`url(#sky-${id})`} />
      <path d="M0 108 L46 70 L74 92 L118 42 L150 80 L178 60 L240 104 V150 H0 Z" fill={`url(#far-${id})`} opacity="0.8" />
      <path d="M118 42 L108 54 L116 52 L122 58 L128 50 L134 56 Z" fill="#f8fafc" />
      <path d="M0 126 L54 96 L92 116 L140 84 L190 112 L240 96 V150 H0 Z" fill={`url(#near-${id})`} />
      <rect x="0" y="0" width="240" height="14" fill="#ffffff" opacity="0.55" />
      <circle cx="9" cy="7" r="2" fill="#94a3b8" />
      <rect x="18" y="5" width="34" height="4" rx="2" fill="#94a3b8" opacity="0.7" />
      <rect x="170" y="5" width="18" height="4" rx="2" fill="#94a3b8" opacity="0.5" />
      <rect x="194" y="5" width="18" height="4" rx="2" fill="#94a3b8" opacity="0.5" />
      <rect x="218" y="5" width="16" height="4" rx="2" fill="#94a3b8" opacity="0.5" />
      <rect x="14" y="30" width="80" height="7" rx="2" fill="#ffffff" opacity="0.9" />
      <rect x="14" y="41" width="56" height="4" rx="2" fill="#ffffff" opacity="0.7" />
    </svg>
  );
}
