/** Pages for signed-out users: no dashboard chrome, the content centred. */
export default function AuthLayout({ children }: LayoutProps<"/">) {
  return <main className="flex flex-1 items-center justify-center px-4 py-16">{children}</main>;
}
