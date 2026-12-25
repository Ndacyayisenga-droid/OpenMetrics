"use client";

import { useQueryState } from "nuqs";
import { ChevronDown, Layers } from "lucide-react";
import { Button } from "@/components/ui/button";
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuRadioGroup,
  DropdownMenuRadioItem,
  DropdownMenuTrigger,
} from "@/components/ui/dropdown-menu";
import { t } from "@/lib/messages";
import { DEFAULT_ENVIRONMENT, environmentParser } from "@/lib/search-params";
import { usePageTransition } from "@/components/layout/PageTransition";

/**
 * The environment whose data the stats pages show, in the URL (`?environment=`). Production is the default and is
 * left out of the URL; an environment the site does not have shows as production, as the pages read it.
 */
export function EnvironmentPicker({ environments, className }: { environments: string[]; className?: string }) {
  const [environment, setEnvironment] = useQueryState("environment", environmentParser);
  const startTransition = usePageTransition();
  const selected = environment && environments.includes(environment) ? environment : DEFAULT_ENVIRONMENT;

  return (
    <DropdownMenu>
      <DropdownMenuTrigger render={<Button variant="outline" className={className} />}>
        <Layers className="size-4 text-muted-foreground" aria-hidden />
        {/* The accessible name keeps the visible environment (WCAG 2.5.3, label in name). */}
        <span className="sr-only">{t("topbar.environment")}: </span>
        <span className="sr-only md:not-sr-only">{selected}</span>
        <ChevronDown className="size-3.5 text-muted-foreground" aria-hidden />
      </DropdownMenuTrigger>
      <DropdownMenuContent align="end">
        <DropdownMenuRadioGroup
          value={selected}
          onValueChange={(value: string) =>
            void setEnvironment(value === DEFAULT_ENVIRONMENT ? null : value, { startTransition })
          }
        >
          {environments.map((name) => (
            <DropdownMenuRadioItem key={name} value={name} closeOnClick>
              {name}
            </DropdownMenuRadioItem>
          ))}
        </DropdownMenuRadioGroup>
      </DropdownMenuContent>
    </DropdownMenu>
  );
}
