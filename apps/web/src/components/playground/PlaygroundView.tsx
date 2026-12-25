"use client";

import { useId, useState, useTransition } from "react";
import Link from "next/link";
import { ArrowRight, Send } from "lucide-react";
import { Panel } from "@/components/common/Panel";
import { SnippetTabs } from "@/components/developers/CodeSnippets";
import { Button } from "@/components/ui/button";
import { Label } from "@/components/ui/label";
import { Switch } from "@/components/ui/switch";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { sendPlaygroundRequest, type SendResult } from "@/lib/data/playground-actions";
import { formatNumber, t, type MessageKey } from "@/lib/messages";
import {
  PLAYGROUND_TEMPLATES,
  playgroundCode,
  playgroundTemplate,
  refreshEventIds,
  type EventIssue,
  type PlaygroundTemplate,
  type TrackingResponse,
} from "@/lib/playground";
import { DEFAULT_ENVIRONMENT, withSite } from "@/lib/search-params";
import { cn } from "@/lib/utils";

const head = "h-9 font-normal text-muted-foreground";

const templateLabel: Record<PlaygroundTemplate, MessageKey> = {
  custom: "playground.template.custom",
  pageview: "playground.template.pageview",
  purchase: "playground.template.purchase",
};

export interface PlaygroundViewProps {
  siteId: string;
  /** The environment the events go to; production when null. */
  environment: string | null;
  /** The site's first allowed hostname, for the page view template's URL. */
  hostname: string | undefined;
  /** The environment's tracking key, shown in the generated code. */
  trackingKey: string;
  /** The public origin of ingest, for the generated code. */
  apiUrl: string;
}

/**
 * The testing playground (docs/ARCHITECTURE.md, D6): a tracking request body to edit, sent through the real pipeline
 * (`POST /t/v1/events` with the environment's tracking key), its answer with the reason code of every rejected or warned
 * event, and the code that sends the same events.
 */
export function PlaygroundView({ siteId, environment, hostname, trackingKey, apiUrl }: PlaygroundViewProps) {
  const id = useId();
  const [body, setBody] = useState(() => playgroundTemplate("custom", hostname));
  const [freshIds, setFreshIds] = useState(true);
  const [result, setResult] = useState<SendResult | null>(null);
  const [pending, startTransition] = useTransition();
  const code = playgroundCode(body, apiUrl, trackingKey);
  const name = environment ?? DEFAULT_ENVIRONMENT;

  const send = () => {
    // A body sent again keeps its event ids only when asked to: otherwise ingest acknowledges it as a retry (section 7.4).
    const sent = freshIds ? refreshEventIds(body) : body;
    if (sent !== body) setBody(sent);
    startTransition(async () => setResult(await sendPlaygroundRequest(siteId, environment, sent)));
  };

  return (
    <div className="flex flex-col gap-5">
      <section className="grid gap-5 xl:grid-cols-2">
        <Panel title={t("playground.request")} contentClassName="flex flex-col gap-4">
          <div className="flex flex-wrap items-center gap-2" role="group" aria-label={t("playground.templates")}>
            <span className="text-sm text-muted-foreground">{t("playground.templates")}</span>
            {PLAYGROUND_TEMPLATES.map((template) => (
              <Button
                key={template}
                type="button"
                variant="outline"
                size="sm"
                className="h-8 font-normal"
                onClick={() => setBody(playgroundTemplate(template, hostname))}
              >
                {t(templateLabel[template])}
              </Button>
            ))}
          </div>
          <div className="flex flex-col gap-2">
            <Label htmlFor={`${id}-body`}>{t("playground.body")}</Label>
            <textarea
              id={`${id}-body`}
              value={body}
              onChange={(event) => setBody(event.target.value)}
              spellCheck={false}
              autoCapitalize="off"
              autoCorrect="off"
              rows={16}
              aria-describedby={`${id}-hint`}
              className="min-h-72 w-full resize-y rounded-lg border border-input bg-muted/40 p-3 font-mono text-[12.5px] leading-relaxed focus-visible:border-ring focus-visible:ring-3 focus-visible:ring-ring/50 focus-visible:outline-none"
            />
            <p id={`${id}-hint`} className="text-[13px] text-muted-foreground">
              {t("playground.bodyHint")}
            </p>
          </div>
          <div className="flex items-center gap-2.5">
            <Switch id={`${id}-fresh`} checked={freshIds} onCheckedChange={(checked: boolean) => setFreshIds(checked)} />
            <Label htmlFor={`${id}-fresh`} className="font-normal">
              {t("playground.freshIds")}
            </Label>
          </div>
          <div className="mt-auto flex flex-wrap items-center justify-between gap-3 border-t border-border pt-4">
            <p className="text-[13px] text-muted-foreground">
              {t(name === DEFAULT_ENVIRONMENT ? "playground.sendsToProduction" : "playground.sendsTo", { environment: name })}
            </p>
            <Button
              type="button"
              onClick={send}
              disabled={pending}
              className="h-9 bg-violet-600 px-3 font-normal text-white hover:bg-violet-700"
            >
              <Send className="size-4" aria-hidden />
              {pending ? t("playground.sending") : t("playground.send")}
            </Button>
          </div>
        </Panel>

        <Panel title={t("playground.response")} contentClassName="flex flex-col gap-4">
          <div aria-live="polite" className="flex flex-col gap-4">
            {result === null ? (
              <p className="text-sm text-muted-foreground">{t("playground.noResponse")}</p>
            ) : result.ok ? (
              <ResponseDetails response={result.response} explorerHref={withSite("/explorer", siteId, environment)} />
            ) : (
              <p role="alert" className="text-sm text-destructive">
                {t(result.error)}
              </p>
            )}
          </div>
        </Panel>
      </section>

      <Panel title={t("playground.code")} contentClassName="flex flex-col gap-4">
        <p className="text-[13px] text-muted-foreground">{t("playground.codeText")}</p>
        {code ? <SnippetTabs snippets={code} label={t("playground.code")} /> : <p className="text-sm text-muted-foreground">{t("playground.noCode")}</p>}
      </Panel>
    </div>
  );
}

/** The status, the request's reason code if it was refused, and the rejected and warned events. */
function ResponseDetails({ response, explorerHref }: { response: TrackingResponse; explorerHref: string }) {
  const accepted = response.status === 202;
  // A request refused as a whole (invalid JSON, a bad key, a rate limit) has no events to count.
  const counted = accepted || response.rejected.length > 0;
  return (
    <>
      <div className="flex flex-wrap items-center gap-3">
        <span
          className={cn(
            "rounded-md px-2 py-0.5 font-mono text-xs",
            accepted ? "bg-emerald-50 text-emerald-700" : "bg-red-50 text-red-700",
          )}
        >
          {`HTTP ${response.status}`}
        </span>
        {counted && (
          <span className="text-sm">
            {t("playground.summary", {
              accepted: formatNumber(response.accepted),
              rejected: formatNumber(response.rejected.length),
              warnings: formatNumber(response.warnings.length),
            })}
          </span>
        )}
      </div>
      {response.code && (
        <dl className="grid grid-cols-[auto_1fr] gap-x-4 gap-y-1.5 text-sm">
          <dt className="text-muted-foreground">{t("playground.code.reason")}</dt>
          <dd className="font-mono text-[13px]">{response.code}</dd>
          {response.title && (
            <>
              <dt className="text-muted-foreground">{t("playground.code.title")}</dt>
              <dd>{response.title}</dd>
            </>
          )}
          {response.detail && (
            <>
              <dt className="text-muted-foreground">{t("playground.code.detail")}</dt>
              <dd>{response.detail}</dd>
            </>
          )}
          {response.requestId && (
            <>
              <dt className="text-muted-foreground">{t("playground.code.requestId")}</dt>
              <dd className="font-mono text-[13px]">{response.requestId}</dd>
            </>
          )}
        </dl>
      )}
      {response.rejected.length > 0 && <Issues title={t("playground.rejected")} issues={response.rejected} />}
      {response.warnings.length > 0 && <Issues title={t("playground.warnings")} issues={response.warnings} />}
      {response.accepted > 0 && (
        <Link href={explorerHref} className="flex w-fit items-center gap-1 text-[13px] text-link hover:underline">
          {t("playground.openExplorer")}
          <ArrowRight className="size-3.5" aria-hidden />
        </Link>
      )}
    </>
  );
}

function Issues({ title, issues }: { title: string; issues: readonly EventIssue[] }) {
  return (
    <div className="overflow-x-auto rounded-lg border border-border">
      <Table className="caption-top">
        <caption className="px-4 pt-3 pb-1 text-left text-sm font-medium">{title}</caption>
        <TableHeader>
          <TableRow>
            <TableHead className={`${head} pl-4`}>{t("playground.col.event")}</TableHead>
            <TableHead className={head}>{t("playground.col.code")}</TableHead>
            <TableHead className={head}>{t("playground.col.pointer")}</TableHead>
            <TableHead className={`${head} pr-4`}>{t("playground.col.detail")}</TableHead>
          </TableRow>
        </TableHeader>
        <TableBody>
          {issues.map((issue, i) => (
            <TableRow key={`${issue.index}/${issue.code}/${i}`}>
              <TableCell className="pl-4 tabular-nums">{`#${issue.index}`}</TableCell>
              <TableCell className="font-mono text-xs">{issue.code}</TableCell>
              <TableCell className="font-mono text-xs">{issue.pointer ?? "—"}</TableCell>
              <TableCell className="pr-4 text-[13px] whitespace-normal">{issue.detail ?? "—"}</TableCell>
            </TableRow>
          ))}
        </TableBody>
      </Table>
    </div>
  );
}
