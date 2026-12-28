package com.openmetrics.teams;

import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.audit.Actor;
import com.openmetrics.audit.AuditLog;
import com.openmetrics.audit.Target;
import com.openmetrics.identity.IdentityProviderAdmin;
import com.openmetrics.identity.IdentityProviderAdmin.InviteeAccount;
import com.openmetrics.identity.UserProfile;
import com.openmetrics.mail.EmailTemplate;
import com.openmetrics.mail.Language;
import com.openmetrics.mail.Mailer;
import com.openmetrics.notifications.Notice;
import com.openmetrics.notifications.NotificationKind;
import com.openmetrics.notifications.Notifications;
import com.openmetrics.organizations.Authorization;
import com.openmetrics.organizations.Membership;
import com.openmetrics.organizations.OrganizationRole;
import com.openmetrics.plans.Entitlements;
import com.openmetrics.plans.Feature;
import com.openmetrics.teams.TeamRepository.Invitation;
import com.openmetrics.teams.TeamRepository.Member;
import com.openmetrics.teams.TeamRepository.OrganizationRow;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * An organization's members and invitations (feature C4; contracts/openapi.yaml, Team tag). The rules:
 * <ul>
 *   <li>owners and admins invite, change roles and remove members ({@link OrganizationRole#canManageMembers()});</li>
 *   <li>only owners make someone an owner, change an owner's role or remove an owner;</li>
 *   <li>an invitation's role can't be higher than the inviter's;</li>
 *   <li>an organization always keeps at least one owner. Changes that count owners lock the organization's row, so
 *       two concurrent changes cannot both remove one of its last two owners.</li>
 * </ul>
 * Invitations are sent to an address; only a user whose verified email is that address can accept one. Only a hash
 * of the link's token is stored. Every change is recorded in the audit log, without email addresses.
 */
@Service
@OnlyInRoles(Role.APP)
class Teams {

    private static final SecureRandom RANDOM = new SecureRandom();

    private static final String LAST_OWNER = "An organization needs at least one owner: make another member an owner first.";

    private final TeamRepository team;

    private final Authorization authorization;

    private final AuditLog auditLog;

    private final Mailer mailer;

    private final IdentityProviderAdmin identityProvider;

    private final TeamProperties properties;

    private final Clock clock;

    private final Entitlements entitlements;

    private final Notifications notifications;

    Teams(final TeamRepository team, final Authorization authorization, final AuditLog auditLog, final Mailer mailer,
            final IdentityProviderAdmin identityProvider, final TeamProperties properties, final Clock clock,
            final Entitlements entitlements, final Notifications notifications) {
        this.notifications = Objects.requireNonNull(notifications, "notifications must not be null");
        this.entitlements = Objects.requireNonNull(entitlements, "entitlements must not be null");
        this.team = Objects.requireNonNull(team, "team must not be null");
        this.authorization = Objects.requireNonNull(authorization, "authorization must not be null");
        this.auditLog = Objects.requireNonNull(auditLog, "auditLog must not be null");
        this.mailer = Objects.requireNonNull(mailer, "mailer must not be null");
        this.identityProvider = Objects.requireNonNull(identityProvider, "identityProvider must not be null");
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    /** The organization's members; for every member. */
    List<Member> members(final UUID userId, final UUID organizationId) {
        authorization.authorize(userId, organizationId, OrganizationRole::canReadSite);
        return team.members(organizationId);
    }

    /** Gives a member another role. */
    @Transactional
    Member changeRole(final UUID userId, final UUID organizationId, final UUID memberId, final OrganizationRole role) {
        final Membership caller = authorization.authorize(userId, organizationId, OrganizationRole::canManageMembers);
        team.lock(organizationId);
        final Member member = team.member(organizationId, memberId)
                .orElseThrow(() -> new MemberNotFoundException("No such member."));
        if (member.role() == role) {
            return member;
        }
        if ((member.role() == OrganizationRole.OWNER || role == OrganizationRole.OWNER)
                && caller.role() != OrganizationRole.OWNER) {
            throw new TeamForbiddenException("Only owners make someone an owner or change an owner's role.");
        }
        if (member.role() == OrganizationRole.OWNER && team.owners(organizationId) == 1) {
            throw new TeamConflictException(LAST_OWNER);
        }
        team.changeRole(organizationId, memberId, role);
        final @Nullable String storedName = team.organization(organizationId)
                .map(TeamRepository.OrganizationRow::name).orElse(null);
        final OrganizationRole before = member.role();
        notifications.send(Notice.localized(NotificationKind.TEAM_ROLE_CHANGED, organizationId, "/settings?tab=team",
                "team_role_changed:" + organizationId + ":" + memberId + ":" + clock.instant().toEpochMilli(),
                language -> {
                    final String name = storedName != null ? storedName
                            : language.text("the organization", "die Organisation");
                    return Notice.Content.of(
                            language.text("Your role in " + name + " is now " + role.value(),
                                    "Ihre Rolle in " + name + " ist jetzt " + roleName(role, language)),
                            language.text("You were " + article(before) + " " + before.value() + " of " + name
                                    + " and are " + article(role) + " " + role.value() + " now.",
                                    "Ihre Rolle in " + name + " wurde von " + roleName(before, language) + " zu "
                                    + roleName(role, language) + " geändert."));
                }), List.of(memberId));
        auditLog.record(Actor.user(userId), "member.role_changed", organization(organizationId),
                Map.of("user_id", memberId.toString(), "from", member.role().value(), "to", role.value()));
        return new Member(member.userId(), member.email(), member.displayName(), role, member.joinedAt());
    }

    /** Removes a member; their account stays. */
    @Transactional
    void remove(final UUID userId, final UUID organizationId, final UUID memberId) {
        final Membership caller = authorization.authorize(userId, organizationId, OrganizationRole::canManageMembers);
        team.lock(organizationId);
        final Member member = team.member(organizationId, memberId)
                .orElseThrow(() -> new MemberNotFoundException("No such member."));
        if (member.role() == OrganizationRole.OWNER && caller.role() != OrganizationRole.OWNER) {
            throw new TeamForbiddenException("Only owners remove an owner.");
        }
        if (member.role() == OrganizationRole.OWNER && team.owners(organizationId) == 1) {
            throw new TeamConflictException(LAST_OWNER);
        }
        team.removeMember(organizationId, memberId);
        auditLog.record(Actor.user(userId), "member.removed", organization(organizationId),
                Map.of("user_id", memberId.toString(), "role", member.role().value()));
    }

    /** Removes the caller from the organization; possible without two-factor authentication, even if it is required. */
    @Transactional
    void leave(final UUID userId, final UUID organizationId) {
        final Membership caller = authorization.authorizeWithoutMfa(userId, organizationId, OrganizationRole::canReadSite);
        team.lock(organizationId);
        if (caller.role() == OrganizationRole.OWNER && team.owners(organizationId) == 1) {
            throw new TeamConflictException(LAST_OWNER);
        }
        team.removeMember(organizationId, userId);
        auditLog.record(Actor.user(userId), "member.left", organization(organizationId),
                Map.of("user_id", userId.toString(), "role", caller.role().value()));
    }

    /** The open invitations; for owners and admins. */
    List<Invitation> invitations(final UUID userId, final UUID organizationId) {
        authorization.authorize(userId, organizationId, OrganizationRole::canManageMembers);
        return team.openInvitations(organizationId);
    }

    /** Invites an address with a role and emails it the link. */
    @Transactional
    Invitation invite(final UUID userId, final UUID organizationId, final String address, final OrganizationRole role) {
        final Membership caller = authorization.authorize(userId, organizationId, OrganizationRole::canManageMembers);
        if (!caller.role().includes(role)) {
            throw new TeamForbiddenException("You can't invite someone with a higher role than your own.");
        }
        final String email = normalized(address);
        team.lock(organizationId);
        if (team.hasMemberWithEmail(organizationId, email)) {
            throw new TeamConflictException("This address belongs to a member of the organization.");
        }
        final Instant now = clock.instant();
        final Invitation open = team.openInvitationTo(organizationId, email).orElse(null);
        if (open != null && !open.expired(now)) {
            throw new TeamConflictException("This address already has an open invitation: send it again instead.");
        }
        if (open != null) {
            team.revokeInvitation(organizationId, open.id(), now);
        }
        final int openInvitations = team.openInvitationCount(organizationId);
        if (openInvitations >= properties.maxOpenInvitations()) {
            throw new TeamConflictException("The organization has " + properties.maxOpenInvitations()
                    + " open invitations: revoke one first.");
        }
        final long members = memberLimit(organizationId);
        if (team.memberCount(organizationId) + openInvitations >= members) {
            throw new TeamConflictException("Your plan allows at most " + members
                    + " members, open invitations included: remove a member or revoke an invitation first.");
        }
        final InviteeAccount account = identityProvider.prepareInvitee(email);
        final String token = token();
        final Instant expiresAt = now.plus(properties.invitationValidity());
        final UUID invitationId = team.insertInvitation(organizationId, email, role, hash(token), userId, expiresAt);
        auditLog.record(Actor.user(userId), "member.invited", organization(organizationId),
                Map.of("invitation_id", invitationId.toString(), "role", role.value()));
        final Invitation invitation = team.openInvitation(organizationId, invitationId).orElseThrow();
        send(invitation, token, account, userId);
        // A user who already has an account with the address also sees it in the notification centre.
        notifications.sendToAddress(Notice.localized(NotificationKind.TEAM_INVITED, organizationId, null,
                "team_invited:" + invitationId, language -> Notice.Content.of(
                        language.text("You're invited to " + invitation.organizationName(),
                                "Sie sind zu " + invitation.organizationName() + " eingeladen"),
                        language.text(inviter(invitation, language) + " invited you to "
                                + invitation.organizationName() + " as " + article(role) + " " + role.value()
                                + ". Accept with the link in the email sent to " + invitation.email() + ".",
                                inviter(invitation, language) + " hat Sie mit der Rolle " + roleName(role, language)
                                + " zu " + invitation.organizationName() + " eingeladen. Nehmen Sie die Einladung "
                                + "über den Link in der E-Mail an " + invitation.email() + " an."))),
                invitation.email());
        return invitation;
    }

    /** The inviter's name, or "a member" when the inviter's account is gone. */
    private static String inviter(final Invitation invitation, final Language language) {
        return invitation.invitedBy() == null ? language.text("A member", "Ein Mitglied") : invitation.invitedBy();
    }

    /** A role's name as the web app shows it: the API value in English, the German name in German. */
    static String roleName(final OrganizationRole role, final Language language) {
        if (language == Language.EN) {
            return role.value();
        }
        return switch (role) {
            case OWNER -> "Inhaber";
            case ADMIN -> "Admin";
            case EDITOR -> "Bearbeiter";
            case VIEWER -> "Betrachter";
        };
    }

    private static String article(final OrganizationRole role) {
        return role == OrganizationRole.ADMIN || role == OrganizationRole.OWNER || role == OrganizationRole.EDITOR
                ? "an" : "a";
    }

    /** Emails an open invitation again with a new link; the previous link stops working. */
    @Transactional
    Invitation resend(final UUID userId, final UUID organizationId, final UUID invitationId) {
        final Membership caller = authorization.authorize(userId, organizationId, OrganizationRole::canManageMembers);
        team.lock(organizationId);
        final Invitation open = team.openInvitation(organizationId, invitationId)
                .orElseThrow(() -> new InvitationNotFoundException("No such invitation."));
        if (!caller.role().includes(open.role())) {
            throw new TeamForbiddenException("You can't invite someone with a higher role than your own.");
        }
        final InviteeAccount account = identityProvider.prepareInvitee(open.email());
        final String token = token();
        team.renewInvitation(invitationId, hash(token), userId, clock.instant().plus(properties.invitationValidity()));
        auditLog.record(Actor.user(userId), "member.invitation_resent", organization(organizationId),
                Map.of("invitation_id", invitationId.toString(), "role", open.role().value()));
        final Invitation invitation = team.openInvitation(organizationId, invitationId).orElseThrow();
        send(invitation, token, account, userId);
        return invitation;
    }

    /** Revokes an open invitation, expired or not. */
    @Transactional
    void revoke(final UUID userId, final UUID organizationId, final UUID invitationId) {
        authorization.authorize(userId, organizationId, OrganizationRole::canManageMembers);
        final Invitation open = team.openInvitation(organizationId, invitationId)
                .orElseThrow(() -> new InvitationNotFoundException("No such invitation."));
        team.revokeInvitation(organizationId, invitationId, clock.instant());
        auditLog.record(Actor.user(userId), "member.invitation_revoked", organization(organizationId),
                Map.of("invitation_id", invitationId.toString(), "role", open.role().value()));
    }

    /** The invitation a link's token names, if it can still be accepted. */
    @Transactional
    Invitation describe(final String token) {
        return acceptable(token);
    }

    /** Makes the user a member with the invitation's role. */
    @Transactional
    AcceptedInvitation accept(final UserProfile user, final String token) {
        final Invitation invitation = acceptable(token);
        if (!invitation.email().equals(user.email().strip().toLowerCase(Locale.ROOT))) {
            throw new TeamForbiddenException("This invitation was sent to another email address: sign in with that "
                    + "address to accept it.");
        }
        team.lock(invitation.organizationId());
        if (team.memberCount(invitation.organizationId()) >= memberLimit(invitation.organizationId())
                && team.member(invitation.organizationId(), user.id()).isEmpty()) {
            throw new TeamConflictException("The organization has as many members as its plan allows: ask an owner "
                    + "or admin to make room.");
        }
        if (!team.addMember(invitation.organizationId(), user.id(), invitation.role())) {
            throw new TeamConflictException("You are already a member of this organization.");
        }
        team.acceptInvitation(invitation.id(), user.id(), clock.instant());
        auditLog.record(Actor.user(user.id()), "member.joined", organization(invitation.organizationId()),
                Map.of("user_id", user.id().toString(), "invitation_id", invitation.id().toString(),
                        "role", invitation.role().value()));
        final OrganizationRow organization = team.organization(invitation.organizationId()).orElseThrow();
        return new AcceptedInvitation(organization, invitation.role());
    }

    /** The most members the organization's plan allows ({@link Feature#TEAM_MEMBERS}). */
    private long memberLimit(final UUID organizationId) {
        return entitlements.allowance(organizationId, Feature.TEAM_MEMBERS).limit(TeamRepository.MAX_MEMBERS);
    }

    private Invitation acceptable(final String token) {
        final Invitation invitation = team.openInvitationWithToken(hash(token.strip()))
                .orElseThrow(() -> new InvitationNotFoundException("This invitation is not valid any more."));
        if (invitation.expired(clock.instant())) {
            throw new InvitationNotFoundException("This invitation is not valid any more.");
        }
        return invitation;
    }

    /** Emails an invitation in the invitee's language, else the inviter's. */
    private void send(final Invitation invitation, final String token, final InviteeAccount account,
            final UUID inviterId) {
        final Language language = Language.of(team.invitationLocale(invitation.email(), inviterId));
        final String note = switch (account) {
            case CREATED -> language.text("We created an account for you: you'll get another email to set it up.",
                    "Wir haben ein Konto für Sie angelegt: Sie erhalten eine weitere E-Mail, um es einzurichten.");
            case EXISTS -> language.text("You already have an account with this address.",
                    "Sie haben bereits ein Konto mit dieser Adresse.");
            case SELF_SERVICE -> language.text(
                    "If you don't have an account yet, create one with this address when you sign in.",
                    "Falls Sie noch kein Konto haben, legen Sie bei der Anmeldung eines mit dieser Adresse an.");
        };
        mailer.send(invitation.email(), EmailTemplate.INVITATION, language, Map.of(
                "inviter", inviter(invitation, language),
                "organization_name", invitation.organizationName(),
                "role", roleName(invitation.role(), language),
                "email", invitation.email(),
                "accept_url", properties.link("/invitations/accept#token=" + token),
                "link_expires", language.time(invitation.expiresAt().atZone(ZoneOffset.UTC)),
                "account_note", note));
    }

    private static Target organization(final UUID organizationId) {
        return Target.of(organizationId, "organization", organizationId);
    }

    /** The address as stored: without surrounding spaces, lowercased. */
    static String normalized(final String address) {
        return address.strip().toLowerCase(Locale.ROOT);
    }

    /** A new token for a link: 32 random bytes, Base64URL without padding (43 characters). */
    static String token() {
        final byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /** The SHA-256 hash of a token, as {@code invitations.token_hash} stores it. */
    static byte[] hash(final String token) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
        } catch (final NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is not available", exception);
        }
    }

    /**
     * The organization a user joined, with the role they got.
     *
     * @param organization the organization
     * @param role the role
     */
    record AcceptedInvitation(OrganizationRow organization, OrganizationRole role) {
    }
}
