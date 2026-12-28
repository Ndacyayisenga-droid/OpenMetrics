import { readdirSync, readFileSync, statSync } from "node:fs";
import { join, resolve } from "node:path";
import { describe, expect, it } from "vitest";
import { AUDIT_GROUPS } from "@/components/settings/audit/AuditLogSettings";
import { messages } from "@/lib/messages";

// The audit log page names every action the backend records. The actions are read from the backend's sources, so a
// new action without a label fails here instead of showing as code on the page.

const BACKEND = resolve(__dirname, "../../../../../../services/backend/src/main/java");
const RESTORE = resolve(__dirname, "../../../../../../deploy/backup");

function javaFiles(directory: string): string[] {
  return readdirSync(directory).flatMap((name) => {
    const path = join(directory, name);
    return statSync(path).isDirectory() ? javaFiles(path) : name.endsWith(".java") ? [path] : [];
  });
}

/** Every dotted string literal in files that write audit records; today these are all actions. */
function recordedActions(): string[] {
  const actions = new Set<string>();
  for (const file of javaFiles(BACKEND)) {
    const source = readFileSync(file, "utf8");
    if (!/\b(audit|auditLog)\.record(Once)?\(/.test(source)) continue;
    for (const match of source.matchAll(/"([a-z][a-z0-9_]*\.[a-z][a-z0-9_]*)"/g)) actions.add(match[1]);
  }
  // A restore re-applies deletions and retention periods in SQL, recording them as the system.
  for (const name of readdirSync(RESTORE).filter((file) => file.endsWith(".sql"))) {
    const source = readFileSync(join(RESTORE, name), "utf8");
    for (const match of source.matchAll(/'system', '([a-z][a-z0-9_]*\.[a-z][a-z0-9_]*)'/g)) actions.add(match[1]);
  }
  return [...actions].sort();
}

describe("audit action labels", () => {
  const actions = recordedActions();

  it("finds the backend's actions", () => {
    expect(actions).toContain("site.retention_changed");
    expect(actions).toContain("export.link_issued");
    expect(actions).toContain("deletion_request.reapplied");
    expect(actions).toContain("site.retention_reapplied");
    expect(actions.length).toBeGreaterThan(40);
  });

  it("has a label for every action the backend records", () => {
    const missing = actions.filter((action) => !(`auditAction.${action}` in messages));
    expect(missing).toEqual([]);
  });

  it("offers a filter group for every action's first part", () => {
    // Recorded for the user's own account, without an organization, so never in an organization's audit log.
    const accountGroups = new Set(["session"]);
    const groups = new Set(AUDIT_GROUPS.map((group) => group.value));
    expect(
      [...new Set(actions.map((action) => action.split(".")[0]))].filter((group) => !groups.has(group) && !accountGroups.has(group)),
    ).toEqual([]);
  });
});
