import Link from "next/link";
import { describeProblem } from "@/lib/api";
import { signOutStaff } from "@/lib/auth-actions";
import { getStaff, isAdmin } from "@/lib/staff";
import type { StaffMember } from "@/lib/types";

/**
 * The frame of every signed-in page: the navigation and the staff member. Without a usable staff account (no second
 * factor, no staff role) it says why instead of the page.
 */
export async function Shell({ children }: { children: (staff: StaffMember) => React.ReactNode }) {
  const staff = await getStaff();
  return (
    <>
      <header className="topbar">
        <span className="brand">Open Metrics · staff</span>
        <nav aria-label="Main">
          <Link href="/">Organizations</Link>
          {staff.ok && isAdmin(staff.data) ? <Link href="/audit">Audit</Link> : null}
        </nav>
        <div className="who">
          {staff.ok ? (
            <span>
              {staff.data.email ?? staff.data.subject} · {staff.data.roles.join(", ")}
            </span>
          ) : null}
          <form action={signOutStaff}>
            <button type="submit" className="link">
              Sign out
            </button>
          </form>
        </div>
      </header>
      <main>
        {staff.ok ? (
          children(staff.data)
        ) : (
          <p role="alert" className="notice error">
            {describeProblem(staff.problem)}
          </p>
        )}
      </main>
    </>
  );
}
