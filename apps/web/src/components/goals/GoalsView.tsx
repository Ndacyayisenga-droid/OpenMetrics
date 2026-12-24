"use client";

import { useState, type FormEvent } from "react";
import {
  ArrowUpRight,
  CircleCheck,
  CirclePlay,
  Download,
  MousePointerClick,
  Percent,
  Plus,
  ShoppingCart,
  Target,
  Trophy,
  UserPlus,
  type LucideIcon,
} from "lucide-react";
import { EmptyState } from "@/components/common/EmptyState";
import { ChangeBadge, MetricCard } from "@/components/common/MetricCard";
import { PageHeader } from "@/components/common/PageHeader";
import { SampleDataNotice } from "@/components/common/SampleData";
import { Panel } from "@/components/common/Panel";
import { TrendChart, TrendLegend, type TrendSeries } from "@/components/common/TrendChart";
import { Button } from "@/components/ui/button";
import {
  Dialog,
  DialogClose,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
  DialogTrigger,
} from "@/components/ui/dialog";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from "@/components/ui/select";
// TODO(P2-14, #99): goals and conversions from the API (Phase 2).
import { goalStats, goalTrend, initialGoals, type Goal, type GoalKind } from "@/lib/app-data";
import { formatNumber, t, type MessageKey } from "@/lib/messages";
import { cn } from "@/lib/utils";

const kindMeta: Record<GoalKind, { icon: LucideIcon; className: string; labelKey: MessageKey }> = {
  signup: { icon: UserPlus, className: "bg-emerald-100 text-emerald-600", labelKey: "goalsPage.type.signup" },
  purchase: { icon: ShoppingCart, className: "bg-blue-100 text-blue-600", labelKey: "goalsPage.type.purchase" },
  download: { icon: Download, className: "bg-violet-100 text-violet-600", labelKey: "goalsPage.type.download" },
  video: { icon: CirclePlay, className: "bg-orange-100 text-orange-500", labelKey: "goalsPage.type.video" },
  custom: { icon: MousePointerClick, className: "bg-slate-100 text-slate-600", labelKey: "goalsPage.type.custom" },
};

const series: TrendSeries[] = [
  { key: "conversions", label: t("goalsPage.seriesConversions"), color: "var(--chart-1)" },
  {
    key: "rate",
    label: t("goalsPage.seriesRate"),
    color: "var(--chart-2)",
    type: "line",
    axis: "right",
    format: (v) => `${v.toFixed(1)}%`,
  },
];

const primaryBtn = "h-9 bg-violet-600 px-3 font-normal text-white hover:bg-violet-700";

function NewGoalDialog({ onCreate }: { onCreate: (name: string, kind: GoalKind) => void }) {
  const [open, setOpen] = useState(false);
  const [name, setName] = useState("");
  const [kind, setKind] = useState<GoalKind>("custom");
  const [error, setError] = useState<string | null>(null);

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!name.trim()) return setError(t("goalsPage.nameRequired"));
    onCreate(name.trim(), kind);
    setName("");
    setKind("custom");
    setError(null);
    setOpen(false);
  }

  return (
    <Dialog open={open} onOpenChange={(next) => { setOpen(next); if (!next) setError(null); }}>
      <DialogTrigger
        render={
          <Button className={primaryBtn}>
            <Plus className="size-4" aria-hidden />
            {t("goalsPage.newGoal")}
          </Button>
        }
      />
      <DialogContent className="gap-5 p-6 sm:max-w-md">
        <DialogHeader>
          <DialogTitle className="text-base font-medium">{t("goalsPage.dialogTitle")}</DialogTitle>
          <DialogDescription>{t("goalsPage.dialogText")}</DialogDescription>
        </DialogHeader>
        <form id="new-goal" onSubmit={submit} className="flex flex-col gap-4" noValidate>
          <div className="flex flex-col gap-2">
            <Label htmlFor="goal-name" className="font-normal">{t("goalsPage.nameLabel")}</Label>
            <Input
              id="goal-name"
              value={name}
              onChange={(e) => setName(e.target.value)}
              placeholder={t("goalsPage.namePlaceholder")}
              aria-invalid={error ? true : undefined}
              aria-describedby={error ? "goal-name-error" : undefined}
              autoFocus
              className="h-9"
            />
            {error && <p id="goal-name-error" className="text-[13px] text-destructive">{error}</p>}
          </div>
          <div className="flex flex-col gap-2">
            <Label id="goal-type-label" className="font-normal">{t("goalsPage.typeLabel")}</Label>
            <Select value={kind} onValueChange={(v) => setKind((v ?? "custom") as GoalKind)}>
              <SelectTrigger className="h-9 w-full" aria-labelledby="goal-type-label">
                <SelectValue>{(v: GoalKind) => t(kindMeta[v].labelKey)}</SelectValue>
              </SelectTrigger>
              <SelectContent>
                {(Object.keys(kindMeta) as GoalKind[]).map((k) => (
                  <SelectItem key={k} value={k}>{t(kindMeta[k].labelKey)}</SelectItem>
                ))}
              </SelectContent>
            </Select>
          </div>
        </form>
        <DialogFooter className="-mx-6 -mb-6 px-6">
          <DialogClose render={<Button variant="outline" className="h-9 font-normal" />}>{t("common.cancel")}</DialogClose>
          <Button type="submit" form="new-goal" className={primaryBtn}>{t("goalsPage.newGoal")}</Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  );
}

function GoalRow({ goal }: { goal: Goal }) {
  const { icon: Icon, className } = kindMeta[goal.kind];
  return (
    <li className="flex items-center gap-3.5">
      <span className={cn("grid size-8 shrink-0 place-items-center rounded-full", className)}>
        <Icon className="size-4" strokeWidth={1.75} aria-hidden />
      </span>
      <div className="min-w-0 flex-1">
        <p className="truncate text-sm">{goal.name}</p>
        <p className="text-[13px] text-muted-foreground">
          {t("goalsPage.goalConversions", { count: formatNumber(goal.conversions) })}
        </p>
      </div>
      {goal.change > 0 && (
        <span className="flex items-center gap-0.5 text-[13px] text-success tabular-nums">
          <ArrowUpRight className="size-3.5" aria-hidden />
          {goal.change.toFixed(1)}%
        </span>
      )}
    </li>
  );
}

export function GoalsView({ initial = initialGoals }: { initial?: Goal[] }) {
  const [goals, setGoals] = useState<Goal[]>(initial);
  const addGoal = (name: string, kind: GoalKind) =>
    setGoals((prev) => [...prev, { id: `g-${Date.now()}`, name, kind, conversions: 0, change: 0 }]);

  return (
    <>
      <PageHeader
        title={t("goalsPage.title")}
        subtitle={t("goalsPage.subtitle")}
        actions={<NewGoalDialog onCreate={addGoal} />}
      />
      {/* TODO(P2-14, #99): remove with the goals API. */}
      <SampleDataNotice />

      <section className="grid gap-5 md:grid-cols-3">
        <MetricCard icon={Trophy} iconClassName="bg-emerald-100 text-emerald-600" label={t("goalsPage.totalGoals")} value={goals.length} />
        <MetricCard
          icon={CircleCheck}
          iconClassName="bg-blue-100 text-blue-600"
          label={t("goalsPage.conversions")}
          value={formatNumber(goalStats.conversions)}
          footer={<ChangeBadge value={goalStats.conversionsChange} />}
        />
        <MetricCard
          icon={Percent}
          iconClassName="bg-violet-100 text-violet-600"
          label={t("goalsPage.rate")}
          value={`${goalStats.rate.toFixed(1)}%`}
          footer={<ChangeBadge value={goalStats.rateChange} />}
        />
      </section>

      <section className="grid gap-5 xl:grid-cols-[1.6fr_1fr]">
        <Panel title={t("goalsPage.overview")} action={<TrendLegend series={series} />} contentClassName="px-3">
          <TrendChart
            label={t("goalsPage.overview")}
            data={goalTrend}
            series={series}
            yTicks={[0, 1000, 2000, 3000, 4000]}
            yFormat={(v) => (v === 0 ? "0" : `${v / 1000}k`)}
            rightTicks={[0, 5, 10, 15, 20]}
            rightFormat={(v) => `${v}%`}
            defaultIndex={22}
            className="h-64"
          />
        </Panel>
        <Panel title={t("goalsPage.yourGoals")}>
          {goals.length === 0 ? (
            <EmptyState
              icon={Target}
              title={t("empty.noGoals.title")}
              description={t("empty.noGoals.text")}
              action={<NewGoalDialog onCreate={addGoal} />}
            />
          ) : (
            <ul className="flex flex-col gap-5">
              {goals.map((g) => (
                <GoalRow key={g.id} goal={g} />
              ))}
            </ul>
          )}
        </Panel>
      </section>
    </>
  );
}
