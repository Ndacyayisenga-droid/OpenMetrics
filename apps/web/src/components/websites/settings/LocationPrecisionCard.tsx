"use client";

import { useState, useTransition } from "react";
import { Panel } from "@/components/common/Panel";
import { updateLocationPrecision, type LocationPrecision } from "@/lib/data/exclusion-actions";
import { t, type MessageKey } from "@/lib/messages";
import { useIdempotencyKey } from "@/lib/use-idempotency-key";

const options: { value: LocationPrecision; label: MessageKey; hint: MessageKey }[] = [
  { value: "city", label: "locationPrecision.city", hint: "locationPrecision.cityHint" },
  { value: "region", label: "locationPrecision.region", hint: "locationPrecision.regionHint" },
  { value: "country", label: "locationPrecision.country", hint: "locationPrecision.countryHint" },
];

/**
 * How precisely the website stores visitors' locations (feature P8). A choice saves at once; the radio buttons show
 * the stored precision, so a failed save leaves it as it was.
 */
export function LocationPrecisionCard({
  siteId,
  precision,
  readOnly = false,
}: {
  siteId: string;
  precision: LocationPrecision;
  readOnly?: boolean;
}) {
  const [saved, setSaved] = useState(precision);
  const [status, setStatus] = useState<{ ok: boolean; message: MessageKey } | null>(null);
  const [pending, startTransition] = useTransition();
  const idempotency = useIdempotencyKey();

  function choose(value: LocationPrecision) {
    if (pending || value === saved) return;
    setStatus(null);
    const key = idempotency.keyFor({ siteId, precision: value });
    startTransition(async () => {
      const result = await updateLocationPrecision(siteId, value, key);
      if (result.ok) {
        idempotency.reset();
        setSaved(result.precision);
        setStatus({ ok: true, message: "locationPrecision.saved" });
        return;
      }
      if (!result.keepKey) idempotency.reset();
      setStatus({ ok: false, message: result.error });
    });
  }

  return (
    <Panel title={t("locationPrecision.title")}>
      <fieldset className="flex flex-col gap-3 text-[13px]" aria-describedby="location-precision-text" disabled={pending || readOnly}>
        <legend className="sr-only">{t("locationPrecision.title")}</legend>
        <p id="location-precision-text" className="text-muted-foreground">
          {t("locationPrecision.text")}
        </p>
        {options.map(({ value, label, hint }) => (
          <label key={value} className="flex cursor-pointer items-start gap-2.5">
            <input
              type="radio"
              name="location-precision"
              value={value}
              checked={saved === value}
              onChange={() => choose(value)}
              className="mt-0.5 size-4 accent-violet-600"
            />
            <span className="flex flex-col">
              <span className="text-sm">{t(label)}</span>
              <span className="text-muted-foreground">{t(hint)}</span>
            </span>
          </label>
        ))}
        <p role="status" className={status?.ok === false ? "text-destructive" : "text-emerald-700"}>
          {status ? t(status.message) : ""}
        </p>
      </fieldset>
    </Panel>
  );
}
