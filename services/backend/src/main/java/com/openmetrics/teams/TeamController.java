package com.openmetrics.teams;

import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.api.TeamApi;
import com.openmetrics.api.model.Invitation;
import com.openmetrics.api.model.InvitationCreate;
import com.openmetrics.api.model.InvitationList;
import com.openmetrics.api.model.InvitationPreview;
import com.openmetrics.api.model.InvitationToken;
import com.openmetrics.api.model.Member;
import com.openmetrics.api.model.MemberList;
import com.openmetrics.api.model.MemberUpdate;
import com.openmetrics.api.model.Organization;
import com.openmetrics.identity.UserProfiles;
import com.openmetrics.organizations.OrganizationRole;
import com.openmetrics.teams.Teams.AcceptedInvitation;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

/**
 * The Team endpoints of the contract ({@link TeamApi}): an organization's members and invitations, and accepting an
 * invitation.
 */
@RestController
@OnlyInRoles(Role.APP)
class TeamController implements TeamApi {

    private final UserProfiles userProfiles;

    private final Teams teams;

    private final Clock clock;

    TeamController(final UserProfiles userProfiles, final Teams teams, final Clock clock) {
        this.userProfiles = Objects.requireNonNull(userProfiles, "userProfiles must not be null");
        this.teams = Objects.requireNonNull(teams, "teams must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    @Override
    public ResponseEntity<MemberList> listMembers(final UUID organizationId) {
        return ResponseEntity.ok(new MemberList(teams.members(userProfiles.current().id(), organizationId).stream()
                .map(TeamController::member).toList()));
    }

    @Override
    public ResponseEntity<Member> updateMember(final UUID organizationId, final UUID userId,
            final MemberUpdate memberUpdate, final @Nullable String idempotencyKey) {
        return ResponseEntity.ok(member(teams.changeRole(userProfiles.current().id(), organizationId, userId,
                OrganizationRole.of(memberUpdate.role().getValue()))));
    }

    @Override
    public ResponseEntity<Void> removeMember(final UUID organizationId, final UUID userId,
            final @Nullable String idempotencyKey) {
        teams.remove(userProfiles.current().id(), organizationId, userId);
        return ResponseEntity.noContent().build();
    }

    @Override
    public ResponseEntity<Void> leaveOrganization(final UUID organizationId, final @Nullable String idempotencyKey) {
        teams.leave(userProfiles.current().id(), organizationId);
        return ResponseEntity.noContent().build();
    }

    @Override
    public ResponseEntity<InvitationList> listInvitations(final UUID organizationId) {
        final Instant now = clock.instant();
        return ResponseEntity.ok(new InvitationList(teams.invitations(userProfiles.current().id(), organizationId)
                .stream().map(invitation -> invitation(invitation, now)).toList()));
    }

    @Override
    public ResponseEntity<Invitation> createInvitation(final UUID organizationId,
            final InvitationCreate invitationCreate, final @Nullable String idempotencyKey) {
        return ResponseEntity.status(HttpStatus.CREATED).body(invitation(teams.invite(userProfiles.current().id(),
                organizationId, invitationCreate.email(), OrganizationRole.of(invitationCreate.role().getValue())),
                clock.instant()));
    }

    @Override
    public ResponseEntity<Invitation> resendInvitation(final UUID organizationId, final UUID invitationId,
            final @Nullable String idempotencyKey) {
        return ResponseEntity.ok(invitation(teams.resend(userProfiles.current().id(), organizationId, invitationId),
                clock.instant()));
    }

    @Override
    public ResponseEntity<Void> revokeInvitation(final UUID organizationId, final UUID invitationId,
            final @Nullable String idempotencyKey) {
        teams.revoke(userProfiles.current().id(), organizationId, invitationId);
        return ResponseEntity.noContent().build();
    }

    @Override
    public ResponseEntity<InvitationPreview> describeInvitation(final InvitationToken invitationToken) {
        // Signed in, like every other operation: the caller's profile is created on their first request.
        userProfiles.current();
        final TeamRepository.Invitation invitation = teams.describe(invitationToken.token());
        return ResponseEntity.ok(new InvitationPreview(invitation.organizationName(), role(invitation.role()),
                invitation.email(), invitation.invitedBy(), invitation.expiresAt().atOffset(ZoneOffset.UTC)));
    }

    @Override
    public ResponseEntity<Organization> acceptInvitation(final InvitationToken invitationToken,
            final @Nullable String idempotencyKey) {
        final AcceptedInvitation accepted = teams.accept(userProfiles.current(), invitationToken.token());
        return ResponseEntity.ok(new Organization(accepted.organization().id(), accepted.organization().name(),
                role(accepted.role()), accepted.organization().requireMfa(),
                accepted.organization().createdAt().atOffset(ZoneOffset.UTC)));
    }

    private static Member member(final TeamRepository.Member member) {
        return new Member(member.userId(), member.email(), member.displayName(), role(member.role()),
                member.joinedAt().atOffset(ZoneOffset.UTC));
    }

    private static Invitation invitation(final TeamRepository.Invitation invitation, final Instant now) {
        return new Invitation(invitation.id(), invitation.email(), role(invitation.role()), invitation.invitedBy(),
                invitation.expired(now) ? Invitation.StatusEnum.EXPIRED : Invitation.StatusEnum.PENDING,
                invitation.expiresAt().atOffset(ZoneOffset.UTC), invitation.createdAt().atOffset(ZoneOffset.UTC));
    }

    private static com.openmetrics.api.model.Role role(final OrganizationRole role) {
        return com.openmetrics.api.model.Role.fromValue(role.value());
    }
}
