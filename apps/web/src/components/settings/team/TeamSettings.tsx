"use client";

import type { Schemas } from "@openmetrics/api-client";
import { useRouter } from "next/navigation";
import { useId, useState, useTransition, type FormEvent } from "react";
import { Panel } from "@/components/common/Panel";
import { ListNote, primaryButton, StatusLine } from "@/components/settings/data/shared";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import type { Team } from "@/lib/data/team";
import {
  changeMemberRole,
  inviteMember,
  leaveOrganization,
  removeMember,
  resendInvitation,
  revokeInvitation,
} from "@/lib/data/team-actions";
import { formatLongDate, t, type MessageKey } from "@/lib/messages";
import { assignableRoles, roleAccess, roleLabel } from "@/lib/roles";
import { useIdempotencyKey } from "@/lib/use-idempotency-key";

/** An organization has at most this many open invitations (contracts/openapi.yaml, `InvitationList`). */
export const MAX_INVITATIONS = 50;

/** A member's name, or their address without one. */
const nameOf = (member: Schemas["Member"]) => member.display_name?.trim() || member.email;

/** The select's classes, like the other selects of the settings (the audit log's filters). */
const selectClass =
  "h-9 rounded-md border border-input bg-transparent px-2.5 text-sm shadow-xs outline-none focus-visible:border-ring focus-visible:ring-3 focus-visible:ring-ring/50 disabled:opacity-50";

/**
 * Settings → Team: the organization's members with their roles, and for owners and admins the open invitations and a
 * form to invite someone by email. Owners and admins change roles up to their own and remove members; only owners
 * touch owners. Everyone can leave, except the last owner. The API enforces all of it; the page hides what the
 * caller's role cannot do.
 */
export function TeamSettings({ team }: { team?: Team }) {
  if (!team) return <ListNote>{t("team.noOrganization")}</ListNote>;
  const { canManageMembers } = roleAccess(team.role);
  const full = (team.invitations?.length ?? 0) >= MAX_INVITATIONS;
  return (
    <div className="flex flex-col gap-5">
      <Panel title={t("team.title")}>
        <div className="flex flex-col gap-5 text-[13px]">
          <p className="text-muted-foreground">{t("team.text", { organization: team.organizationName })}</p>
          {canManageMembers ? (
            full ? (
              <ListNote>{t("team.invitationLimit")}</ListNote>
            ) : (
              <InviteForm organizationId={team.organizationId} role={team.role} />
            )
          ) : (
            <ListNote>{t("team.readOnly")}</ListNote>
          )}
          {team.members === null ? (
            <ListNote>{t("team.membersFailed")}</ListNote>
          ) : (
            <ul className="divide-y divide-border" aria-label={t("team.membersLabel")}>
              {team.members.map((member) => (
                <MemberRow key={member.user_id} team={team} member={member} />
              ))}
            </ul>
          )}
        </div>
      </Panel>
      {canManageMembers && (
        <Panel title={t("team.invitations")}>
          {team.invitations === null ? (
            <ListNote>{t("team.invitationsFailed")}</ListNote>
          ) : team.invitations.length === 0 ? (
            <ListNote>{t("team.noInvitations")}</ListNote>
          ) : (
            <ul className="divide-y divide-border text-[13px]" aria-label={t("team.invitationsLabel")}>
              {team.invitations.map((invitation) => (
                <InvitationRow key={invitation.id} team={team} invitation={invitation} />
              ))}
            </ul>
          )}
        </Panel>
      )}
    </div>
  );
}

function InviteForm({ organizationId, role }: { organizationId: string; role: Schemas["Role"] }) {
  const id = useId();
  const roles = assignableRoles(role);
  const [email, setEmail] = useState("");
  const [invitedRole, setInvitedRole] = useState<Schemas["Role"]>("viewer");
  const [emailInvalid, setEmailInvalid] = useState(false);
  const [status, setStatus] = useState<{ ok: boolean; message: MessageKey } | null>(null);
  const [pending, startTransition] = useTransition();
  const idempotency = useIdempotencyKey();

  function onSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (pending) return;
    const address = email.trim();
    if (!/^[^\s@]+@[^\s@]+$/.test(address)) {
      setEmailInvalid(true);
      setStatus({ ok: false, message: "team.emailInvalid" });
      return;
    }
    const body: Schemas["InvitationCreate"] = { email: address, role: invitedRole };
    const key = idempotency.keyFor({ organizationId, body });
    setEmailInvalid(false);
    setStatus(null);
    startTransition(async () => {
      const result = await inviteMember(organizationId, body, key);
      if (result.ok) {
        idempotency.reset();
        setEmail("");
        setStatus({ ok: true, message: "team.invited" });
        return;
      }
      if (!result.keepKey) idempotency.reset();
      setEmailInvalid(result.emailField === true);
      setStatus({ ok: false, message: result.error });
    });
  }

  return (
    <form onSubmit={onSubmit} aria-label={t("team.inviteLabel")} className="flex flex-col gap-3" noValidate>
      <div className="flex flex-col gap-3 sm:flex-row sm:items-end">
        <div className="flex flex-1 flex-col gap-1.5">
          <Label htmlFor={`${id}-email`} className="font-normal">{t("team.email")}</Label>
          <Input
            id={`${id}-email`}
            type="email"
            autoComplete="off"
            value={email}
            maxLength={254}
            onChange={(e) => setEmail(e.target.value)}
            aria-invalid={emailInvalid || undefined}
            placeholder={t("team.emailPlaceholder")}
          />
        </div>
        <div className="flex flex-col gap-1.5">
          <Label htmlFor={`${id}-role`} className="font-normal">{t("team.role")}</Label>
          <select
            id={`${id}-role`}
            className={selectClass}
            value={invitedRole}
            onChange={(e) => setInvitedRole(e.target.value as Schemas["Role"])}
          >
            {roles.map((value) => (
              <option key={value} value={value}>
                {roleLabel(value)}
              </option>
            ))}
          </select>
        </div>
        <Button type="submit" disabled={pending} className={primaryButton}>
          {pending ? t("dataSettings.sending") : t("team.invite")}
        </Button>
      </div>
      <p className="text-xs text-muted-foreground">{t("team.inviteHint")}</p>
      <StatusLine status={status} />
    </form>
  );
}

function MemberRow({ team, member }: { team: Team; member: Schemas["Member"] }) {
  const router = useRouter();
  const self = member.user_id === team.userId;
  const name = nameOf(member);
  const { canManageMembers } = roleAccess(team.role);
  // Owners change everyone; admins everyone but owners. Nobody changes their own role here.
  const manageable = canManageMembers && !self && (member.role !== "owner" || team.role === "owner");
  const [confirming, setConfirming] = useState(false);
  const [error, setError] = useState<MessageKey | null>(null);
  const [pending, startTransition] = useTransition();
  const roleKey = useIdempotencyKey();
  const removeKey = useIdempotencyKey();

  function changeRole(role: Schemas["Role"]) {
    const key = roleKey.keyFor({ user: member.user_id, role });
    setError(null);
    startTransition(async () => {
      const result = await changeMemberRole(team.organizationId, member.user_id, role, key);
      if (result.ok) {
        roleKey.reset();
        return;
      }
      if (!result.keepKey) roleKey.reset();
      setError(result.error);
    });
  }

  function remove() {
    const key = removeKey.keyFor(member.user_id);
    setError(null);
    startTransition(async () => {
      const result = self
        ? await leaveOrganization(team.organizationId, key)
        : await removeMember(team.organizationId, member.user_id, key);
      if (result.ok) {
        removeKey.reset();
        setConfirming(false);
        if (self) router.push("/");
        return;
      }
      if (!result.keepKey) removeKey.reset();
      setError(result.error);
    });
  }

  const action = self ? t("team.leave") : t("team.remove");
  const question = self
    ? t("team.confirmLeave", { organization: team.organizationName })
    : t("team.confirmRemove", { name });
  return (
    <li className="flex flex-wrap items-center gap-3 py-3">
      <div className="min-w-0 flex-1">
        <p className="text-sm">
          {name}
          {self && <span className="ml-2 text-xs text-muted-foreground">{t("team.you")}</span>}
        </p>
        <p className="text-muted-foreground">
          {member.display_name?.trim() ? `${member.email} · ` : ""}
          {t("team.joined", { date: formatLongDate(member.joined_at) })}
        </p>
        {error && (
          <p className="mt-1 text-destructive" role="alert">
            {t(error)}
          </p>
        )}
      </div>
      {manageable ? (
        <select
          aria-label={t("team.roleOf", { name })}
          className={selectClass}
          value={member.role}
          disabled={pending}
          onChange={(e) => changeRole(e.target.value as Schemas["Role"])}
        >
          {assignableRoles(team.role).map((value) => (
            <option key={value} value={value}>
              {roleLabel(value)}
            </option>
          ))}
        </select>
      ) : (
        <span className="rounded-md border border-border px-2 py-1 text-muted-foreground">{roleLabel(member.role)}</span>
      )}
      {(manageable || self) &&
        (confirming ? (
          <div className="flex flex-wrap items-center gap-2" role="group" aria-label={question}>
            <span>{question}</span>
            <Button variant="destructive" className="h-8 font-normal" disabled={pending} onClick={remove}>
              {action}
            </Button>
            <Button variant="outline" className="h-8 font-normal" disabled={pending} onClick={() => setConfirming(false)}>
              {t("team.cancel")}
            </Button>
          </div>
        ) : (
          <Button variant="outline" className="h-8 font-normal" onClick={() => setConfirming(true)}>
            {action}
            {!self && (
              <>
                {" "}
                <span className="sr-only">{name}</span>
              </>
            )}
          </Button>
        ))}
    </li>
  );
}

function InvitationRow({ team, invitation }: { team: Team; invitation: Schemas["Invitation"] }) {
  // Owners' invitations are for owners to send again (the API's rule for resending).
  const resendable = assignableRoles(team.role).includes(invitation.role);
  const [confirming, setConfirming] = useState(false);
  const [status, setStatus] = useState<{ ok: boolean; message: MessageKey } | null>(null);
  const [pending, startTransition] = useTransition();
  const resendKey = useIdempotencyKey();
  const revokeKey = useIdempotencyKey();

  function resend() {
    const key = resendKey.keyFor(invitation.id);
    setStatus(null);
    startTransition(async () => {
      const result = await resendInvitation(team.organizationId, invitation.id, key);
      if (result.ok) {
        resendKey.reset();
        setStatus({ ok: true, message: "team.resent" });
        return;
      }
      if (!result.keepKey) resendKey.reset();
      setStatus({ ok: false, message: result.error });
    });
  }

  function revoke() {
    const key = revokeKey.keyFor(invitation.id);
    setStatus(null);
    startTransition(async () => {
      const result = await revokeInvitation(team.organizationId, invitation.id, key);
      if (result.ok) {
        revokeKey.reset();
        setConfirming(false);
        return;
      }
      if (!result.keepKey) revokeKey.reset();
      setStatus({ ok: false, message: result.error });
    });
  }

  const question = t("team.confirmRevoke", { email: invitation.email });
  return (
    <li className="flex flex-wrap items-center gap-3 py-3">
      <div className="min-w-0 flex-1">
        <p className="text-sm">
          {invitation.email}
          <span className="ml-2 text-xs text-muted-foreground">{roleLabel(invitation.role)}</span>
          {invitation.status === "expired" && <span className="ml-2 text-xs text-destructive">{t("team.expired")}</span>}
        </p>
        <p className="text-muted-foreground">
          {invitation.status === "expired"
            ? t("team.expiredOn", { date: formatLongDate(invitation.expires_at) })
            : t("team.expiresOn", { date: formatLongDate(invitation.expires_at) })}
          {invitation.invited_by ? ` · ${t("team.invitedBy", { name: invitation.invited_by })}` : ""}
        </p>
        {status && (
          <p className={status.ok ? "mt-1 text-emerald-700" : "mt-1 text-destructive"} role={status.ok ? "status" : "alert"}>
            {t(status.message)}
          </p>
        )}
      </div>
      {confirming ? (
        <div className="flex flex-wrap items-center gap-2" role="group" aria-label={question}>
          <span>{question}</span>
          <Button variant="destructive" className="h-8 font-normal" disabled={pending} onClick={revoke}>
            {t("team.revoke")}
          </Button>
          <Button variant="outline" className="h-8 font-normal" disabled={pending} onClick={() => setConfirming(false)}>
            {t("team.cancel")}
          </Button>
        </div>
      ) : (
        <>
          {resendable && (
            <Button variant="outline" className="h-8 font-normal" disabled={pending} onClick={resend}>
              {t("team.resend")} <span className="sr-only">{invitation.email}</span>
            </Button>
          )}
          <Button variant="outline" className="h-8 font-normal" disabled={pending} onClick={() => setConfirming(true)}>
            {t("team.revoke")} <span className="sr-only">{invitation.email}</span>
          </Button>
        </>
      )}
    </li>
  );
}
