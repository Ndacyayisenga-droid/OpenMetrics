"use client";

import { useId, useState, useTransition, type FormEvent } from "react";
import { Trash2 } from "lucide-react";
import type { Schemas } from "@openmetrics/api-client";
import { Panel } from "@/components/common/Panel";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from "@/components/ui/select";
import { Switch } from "@/components/ui/switch";
import { createAlertRule, deleteAlertRule, saveNotificationSetting } from "@/lib/data/notification-actions";
import type { NotificationPreferences, SiteAlerts } from "@/lib/data/notifications";
import { formatNumber, t, type MessageKey } from "@/lib/messages";
import { useIdempotencyKey } from "@/lib/use-idempotency-key";

const primaryBtn = "h-9 bg-violet-600 px-3 font-normal text-white hover:bg-violet-700";

type Kind = Schemas["NotificationKind"];
type Setting = Schemas["NotificationSetting"];
type RuleType = Schemas["AlertRuleType"];
type Metric = Schemas["AlertRuleMetric"];

/** The kinds in the order and groups the settings show them. */
export const GROUPS: { title: MessageKey; kinds: Kind[] }[] = [
  { title: "notifications.group.usage", kinds: ["usage_soft", "usage_grace", "usage_hard"] },
  { title: "notifications.group.billing", kinds: ["billing_trial_ending", "billing_early_access_ending", "billing_payment_failed", "billing_ended"] },
  { title: "notifications.group.team", kinds: ["team_invited", "team_role_changed"] },
  { title: "notifications.group.alerts", kinds: ["alert_traffic", "alert_goal"] },
  { title: "notifications.group.account", kinds: ["suspension"] },
];

/** Kinds whose email another part of Open Metrics sends, so they are in the app only. */
const IN_APP_ONLY: readonly Kind[] = ["team_invited"];

const RULE_TYPES: readonly RuleType[] = ["traffic_drop", "traffic_spike", "goal_below"];
const METRICS: readonly Metric[] = ["visitors", "pageviews"];

/** The largest threshold of a rule (contracts/openapi.yaml, `AlertRuleInput`; the backend's `AlertRules`). */
export function maxThreshold(type: RuleType): number {
  return type === "traffic_drop" ? 100 : type === "traffic_spike" ? 1000 : 1_000_000;
}

/**
 * Settings → Notifications (C8): the user's channels per kind of notification, saved at once, and the current
 * website's traffic and goal alerts, which owners, admins and editors add and delete.
 */
export function NotificationSettings({ preferences }: { preferences: NotificationPreferences }) {
  return (
    <div className="grid gap-5">
      <ChannelsCard initial={preferences.settings} />
      <AlertRulesCard alerts={preferences.alerts} />
    </div>
  );
}

function ChannelsCard({ initial }: { initial: Setting[] | null }) {
  const [settings, setSettings] = useState(initial);
  const [error, setError] = useState<MessageKey | null>(null);
  const [pending, startTransition] = useTransition();
  const idempotency = useIdempotencyKey();

  if (settings === null) {
    return (
      <Panel title={t("notifications.channelsTitle")}>
        <p role="status" className="text-[13px] text-muted-foreground">
          {t("notifications.settingsUnavailable")}
        </p>
      </Panel>
    );
  }
  const byKind = new Map(settings.map((setting) => [setting.kind, setting]));

  function change(setting: Setting, channel: "email" | "in_app", checked: boolean) {
    if (pending) return;
    setError(null);
    const next = { kind: setting.kind, email: setting.email, in_app: setting.in_app, [channel]: checked };
    const key = idempotency.keyFor(next);
    startTransition(async () => {
      const result = await saveNotificationSetting(next, key);
      if (result.ok) {
        idempotency.reset();
        setSettings(result.value);
        return;
      }
      if (!result.keepKey) idempotency.reset();
      setError(result.error);
    });
  }

  return (
    <Panel title={t("notifications.channelsTitle")}>
      <p className="mb-4 text-[13px] text-muted-foreground">{t("notifications.channelsText")}</p>
      <div className="flex flex-col gap-6">
        {GROUPS.map((group) => (
          <table key={group.title} className="w-full max-w-2xl text-sm">
            <caption className="mb-1 text-left text-[13px] font-medium">{t(group.title)}</caption>
            <thead className="sr-only">
              <tr>
                <th scope="col">{t("notifications.kind")}</th>
                <th scope="col">{t("notifications.email")}</th>
                <th scope="col">{t("notifications.inApp")}</th>
              </tr>
            </thead>
            <tbody>
              {group.kinds.map((kind) => {
                const setting = byKind.get(kind);
                if (!setting) return null;
                const label = t(`notifications.kind.${kind}` satisfies MessageKey);
                const noEmail = IN_APP_ONLY.includes(kind);
                return (
                  <tr key={kind} className="border-b border-border/60 last:border-0">
                    <th scope="row" className="py-2.5 pr-4 text-left font-normal">
                      <span className="flex flex-wrap items-center gap-2">
                        {label}
                        {setting.required && (
                          <Badge variant="secondary" className="rounded-full font-normal">
                            {t("notifications.required")}
                          </Badge>
                        )}
                      </span>
                      {noEmail && <span className="block text-[12px] text-muted-foreground">{t("notifications.inAppOnly")}</span>}
                    </th>
                    <td className="w-28 py-2.5">
                      <label className="flex items-center gap-2 text-[13px] text-muted-foreground">
                        <Switch
                          checked={setting.email}
                          disabled={pending || setting.required || noEmail}
                          onCheckedChange={(checked: boolean) => change(setting, "email", checked)}
                          aria-label={t("notifications.emailFor", { kind: label })}
                          className="data-checked:bg-chart-1"
                        />
                        <span aria-hidden>{t("notifications.email")}</span>
                      </label>
                    </td>
                    <td className="w-28 py-2.5">
                      <label className="flex items-center gap-2 text-[13px] text-muted-foreground">
                        <Switch
                          checked={setting.in_app}
                          disabled={pending || setting.required}
                          onCheckedChange={(checked: boolean) => change(setting, "in_app", checked)}
                          aria-label={t("notifications.inAppFor", { kind: label })}
                          className="data-checked:bg-chart-1"
                        />
                        <span aria-hidden>{t("notifications.inApp")}</span>
                      </label>
                    </td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        ))}
      </div>
      {error && (
        <p role="alert" className="mt-3 text-[13px] text-destructive">
          {t(error)}
        </p>
      )}
    </Panel>
  );
}

/** A rule as a sentence, such as "Visitors fall 50% or more below the 7-day average". */
export function describeRule(rule: Schemas["AlertRule"], goals: SiteAlerts["goals"]): string {
  if (rule.type === "goal_below") {
    const goal = goals.find((candidate) => candidate.id === rule.goal_id)?.name ?? t("alerts.unknownGoal");
    return t("alerts.describe.goal_below", { goal, threshold: formatNumber(rule.threshold) });
  }
  const metric = t(`alerts.metric.${rule.metric ?? "visitors"}` satisfies MessageKey);
  return t(`alerts.describe.${rule.type}` satisfies MessageKey, { metric, threshold: formatNumber(rule.threshold) });
}

function AlertRulesCard({ alerts }: { alerts?: SiteAlerts }) {
  const [rules, setRules] = useState(alerts?.rules ?? null);
  const [error, setError] = useState<MessageKey | null>(null);
  const [deleting, setDeleting] = useState<string | null>(null);
  const [pending, startTransition] = useTransition();
  const deletion = useIdempotencyKey();

  if (!alerts) {
    return (
      <Panel title={t("alerts.title")}>
        <p className="text-[13px] text-muted-foreground">{t("alerts.noSite")}</p>
      </Panel>
    );
  }
  const site = alerts;

  function remove(ruleId: string) {
    if (pending) return;
    setError(null);
    setDeleting(ruleId);
    const key = deletion.keyFor({ ruleId });
    startTransition(async () => {
      const result = await deleteAlertRule(site.siteId, ruleId, key);
      setDeleting(null);
      if (result.ok) {
        deletion.reset();
        setRules((current) => current?.filter((rule) => rule.id !== ruleId) ?? current);
        return;
      }
      if (!result.keepKey) deletion.reset();
      setError(result.error);
    });
  }

  return (
    <Panel title={t("alerts.title")}>
      <p className="mb-4 text-[13px] text-muted-foreground">{t("alerts.text", { site: site.siteName })}</p>
      {rules === null ? (
        <p role="status" className="text-[13px] text-muted-foreground">
          {t("alerts.unavailable")}
        </p>
      ) : rules.length === 0 ? (
        <p className="text-[13px] text-muted-foreground">{t("alerts.empty")}</p>
      ) : (
        <ul className="flex max-w-2xl flex-col divide-y divide-border/60" aria-label={t("alerts.listLabel", { site: site.siteName })}>
          {rules.map((rule) => {
            const description = describeRule(rule, site.goals);
            return (
              <li key={rule.id} className="flex items-center justify-between gap-4 py-2.5 text-sm">
                <span>{description}</span>
                {site.canEdit && (
                  <Button
                    variant="ghost"
                    size="icon"
                    disabled={pending}
                    onClick={() => remove(rule.id)}
                    aria-label={t("alerts.delete", { rule: description })}
                  >
                    <Trash2 className={`size-4 ${deleting === rule.id ? "animate-pulse" : ""}`} aria-hidden />
                  </Button>
                )}
              </li>
            );
          })}
        </ul>
      )}
      {error && (
        <p role="alert" className="mt-3 text-[13px] text-destructive">
          {t(error)}
        </p>
      )}
      {site.canEdit ? (
        rules !== null && <AddRuleForm alerts={site} onAdded={(rule) => setRules((current) => [...(current ?? []), rule])} />
      ) : (
        <p className="mt-4 text-[13px] text-muted-foreground">{t("alerts.readOnly")}</p>
      )}
    </Panel>
  );
}

function AddRuleForm({ alerts, onAdded }: { alerts: SiteAlerts; onAdded: (rule: Schemas["AlertRule"]) => void }) {
  const id = useId();
  const [type, setType] = useState<RuleType>("traffic_drop");
  const [metric, setMetric] = useState<Metric>("visitors");
  const [goalId, setGoalId] = useState<string>(alerts.goals[0]?.id ?? "");
  const [threshold, setThreshold] = useState("50");
  const [error, setError] = useState<MessageKey | null>(null);
  const [status, setStatus] = useState<string | null>(null);
  const [pending, startTransition] = useTransition();
  const idempotency = useIdempotencyKey();
  const goalRule = type === "goal_below";
  const max = maxThreshold(type);

  function submit(event: FormEvent) {
    event.preventDefault();
    if (pending) return;
    setError(null);
    setStatus(null);
    const value = Number(threshold);
    if (!Number.isInteger(value) || value < 1 || value > max) {
      setError(goalRule ? "alerts.thresholdGoal" : type === "traffic_drop" ? "alerts.thresholdDrop" : "alerts.thresholdSpike");
      return;
    }
    if (goalRule && !goalId) {
      setError("alerts.noGoals");
      return;
    }
    const rule: Schemas["AlertRuleInput"] = goalRule
      ? { type, goal_id: goalId, threshold: value }
      : { type, metric, threshold: value };
    const key = idempotency.keyFor(rule);
    startTransition(async () => {
      const result = await createAlertRule(alerts.siteId, rule, key);
      if (result.ok) {
        idempotency.reset();
        onAdded(result.value);
        setStatus(t("alerts.added", { rule: describeRule(result.value, alerts.goals) }));
        return;
      }
      if (!result.keepKey) idempotency.reset();
      setError(result.error);
    });
  }

  return (
    <form onSubmit={submit} className="mt-5 flex max-w-2xl flex-col gap-4 border-t border-border/60 pt-4" noValidate>
      <h3 className="text-[13px] font-medium">{t("alerts.addTitle")}</h3>
      <div className="grid gap-4 sm:grid-cols-3">
        <div className="flex flex-col gap-2">
          <Label id={`${id}-type`} className="font-normal">{t("alerts.field.type")}</Label>
          <Select
            value={type}
            onValueChange={(value) => {
              const next = (value ?? "traffic_drop") as RuleType;
              setType(next);
              setThreshold(next === "goal_below" ? "1" : "50");
            }}
          >
            <SelectTrigger className="h-9 w-full" aria-labelledby={`${id}-type`}>
              <SelectValue>{(value: RuleType) => t(`alerts.type.${value}` satisfies MessageKey)}</SelectValue>
            </SelectTrigger>
            <SelectContent>
              {RULE_TYPES.map((option) => (
                <SelectItem key={option} value={option}>{t(`alerts.type.${option}` satisfies MessageKey)}</SelectItem>
              ))}
            </SelectContent>
          </Select>
        </div>
        {goalRule ? (
          <div className="flex flex-col gap-2">
            <Label id={`${id}-goal`} className="font-normal">{t("alerts.field.goal")}</Label>
            <Select value={goalId} onValueChange={(value) => setGoalId(value ?? "")} disabled={alerts.goals.length === 0}>
              <SelectTrigger className="h-9 w-full" aria-labelledby={`${id}-goal`}>
                <SelectValue>
                  {(value: string) => alerts.goals.find((goal) => goal.id === value)?.name ?? t("alerts.noGoalsShort")}
                </SelectValue>
              </SelectTrigger>
              <SelectContent>
                {alerts.goals.map((goal) => (
                  <SelectItem key={goal.id} value={goal.id}>{goal.name}</SelectItem>
                ))}
              </SelectContent>
            </Select>
          </div>
        ) : (
          <div className="flex flex-col gap-2">
            <Label id={`${id}-metric`} className="font-normal">{t("alerts.field.metric")}</Label>
            <Select value={metric} onValueChange={(value) => setMetric((value ?? "visitors") as Metric)}>
              <SelectTrigger className="h-9 w-full" aria-labelledby={`${id}-metric`}>
                <SelectValue>{(value: Metric) => t(`alerts.metric.${value}` satisfies MessageKey)}</SelectValue>
              </SelectTrigger>
              <SelectContent>
                {METRICS.map((option) => (
                  <SelectItem key={option} value={option}>{t(`alerts.metric.${option}` satisfies MessageKey)}</SelectItem>
                ))}
              </SelectContent>
            </Select>
          </div>
        )}
        <div className="flex flex-col gap-2">
          <Label htmlFor={`${id}-threshold`} className="font-normal">
            {t(goalRule ? "alerts.field.conversions" : "alerts.field.percent")}
          </Label>
          <Input
            id={`${id}-threshold`}
            type="number"
            inputMode="numeric"
            min={1}
            max={max}
            value={threshold}
            onChange={(event) => setThreshold(event.target.value)}
            aria-invalid={error?.startsWith("alerts.threshold") ? true : undefined}
            aria-describedby={`${id}-hint`}
            className="h-9"
          />
        </div>
      </div>
      <p id={`${id}-hint`} className="text-[13px] text-muted-foreground">
        {t(goalRule ? "alerts.hint.goal" : "alerts.hint.traffic")}
      </p>
      {error && (
        <p role="alert" className="text-[13px] text-destructive">
          {t(error)}
        </p>
      )}
      <p role="status" className="text-[13px] text-muted-foreground empty:hidden">
        {status ?? ""}
      </p>
      <div>
        <Button type="submit" disabled={pending} className={primaryBtn}>
          {pending ? t("alerts.adding") : t("alerts.add")}
        </Button>
      </div>
    </form>
  );
}
