# Roles

Each member of an organization has a role. The role decides what the member can see and change. Everyone in the organization can see all of its websites and their numbers.

| Role | Can |
| --- | --- |
| **Viewer** | See the websites, their numbers and settings. Save reports and segments, add annotations, and change or delete their own. |
| **Editor** | Everything a viewer can, and create, change and delete goals, funnels, email reports and [alerts](notifications.md#alerts). Change or delete any report, segment or annotation. |
| **Admin** | Everything an editor can, and add websites and change their settings, hostnames, environments and tracking keys. Manage event schemas, API keys and shared links. Read the audit log. Export, import and delete data. Invite people and change or remove members, up to the admin role. |
| **Owner** | Everything an admin can, and rename or delete the organization and remove websites. Invite owners and change or remove other owners. |

The app hides what your role can't change. If you need more access, ask an owner of your organization.

Any member can leave an organization. An organization always keeps at least one owner: the last owner can't leave, be removed or get another role until someone else is an owner too.

To invite people or change roles, see [Team](team.md).

## With the API

Every operation of the [OpenAPI contract](https://github.com/Ndacyayisenga-droid/OpenMetrics/blob/main/contracts/openapi.yaml) names the lowest role it needs in `x-required-role`. Secret API keys aren't members, so roles don't apply to them. A member whose role is too low gets `403 forbidden`. Changing or deleting what another member saved can need a higher role, which the operation names in `x-others-role`.
