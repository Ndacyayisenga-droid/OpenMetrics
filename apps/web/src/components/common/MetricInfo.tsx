import Link from "next/link";
import { Info } from "lucide-react";
import { Popover, PopoverContent, PopoverTrigger } from "@/components/ui/popover";
import { glossaryDefinition, glossaryHref, glossaryTerm, type GlossaryId } from "@/lib/glossary";
import { t } from "@/lib/messages";
import { cn } from "@/lib/utils";

interface MetricInfoProps {
  /** The glossary entries of the numbers next to the button. */
  ids: readonly GlossaryId[];
  /** What the button explains, for its accessible name: "About {label}". */
  label: string;
  /** A sentence added after the definitions. */
  note?: string;
  className?: string;
}

/** An info button whose popover gives the glossary definitions, each term linking to its glossary entry. */
export function MetricInfo({ ids, label, note, className }: MetricInfoProps) {
  return (
    <Popover>
      {/* openOnHover keeps the desktop tooltip feel; a tap or Enter opens it everywhere else. */}
      <PopoverTrigger
        openOnHover
        delay={150}
        aria-label={t("glossary.about", { metric: label })}
        className={cn(
          "grid size-6 shrink-0 place-items-center rounded-full text-muted-foreground transition-colors outline-none hover:text-foreground focus-visible:ring-3 focus-visible:ring-ring/50",
          className,
        )}
      >
        <Info className="size-3.5" strokeWidth={2} aria-hidden />
      </PopoverTrigger>
      <PopoverContent side="top" className="flex w-72 flex-col gap-2 text-xs leading-relaxed">
        {ids.map((id) => (
          <p key={id}>
            <Link href={glossaryHref(id)} className="font-medium text-violet-700 underline underline-offset-2 hover:text-violet-800">
              {t(glossaryTerm(id))}
            </Link>
            : {t(glossaryDefinition(id))}
          </p>
        ))}
        {note && <p className="text-muted-foreground">{note}</p>}
      </PopoverContent>
    </Popover>
  );
}
