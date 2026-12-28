import type { Metadata } from "next";
import Link from "next/link";
import { OrganizationView } from "@/components/OrganizationView";
import { Shell } from "@/components/Shell";
import { adminApi, describeProblem } from "@/lib/api";
import { isAdmin } from "@/lib/staff";
import type { AdminPlan, OrganizationDetail } from "@/lib/types";

export const metadata: Metadata = { title: "Organization" };

const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

export default async function OrganizationPage({ params }: { params: Promise<{ id: string }> }) {
  const { id } = await params;
  const [organization, plans] = UUID.test(id)
    ? await Promise.all([
      adminApi<OrganizationDetail>("GET", `/internal/admin/v1/organizations/${id}`),
      adminApi<{ data: AdminPlan[] }>("GET", "/internal/admin/v1/plans"),
    ])
    : [null, null];
  return (
    <Shell>
      {(staff) => (
        <>
          <p>
            <Link href="/">← Organizations</Link>
          </p>
          {organization === null ? (
            <p role="alert" className="notice error">Not an organization ID.</p>
          ) : organization.ok ? (
            <OrganizationView organization={organization.data} plans={plans?.ok ? plans.data.data : []}
              admin={isAdmin(staff)} />
          ) : (
            <p role="alert" className="notice error">
              {describeProblem(organization.problem)}
            </p>
          )}
        </>
      )}
    </Shell>
  );
}
