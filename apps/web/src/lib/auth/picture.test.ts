import { describe, expect, it } from "vitest";
import { providerPicture } from "@/lib/auth/picture";

const issuer = "https://auth.example.com";

describe("providerPicture", () => {
  it("keeps a picture the identity provider serves", () => {
    const picture = "https://auth.example.com/assets/v1/301/users/302/avatar?v=3";
    expect(providerPicture(picture, issuer)).toBe(picture);
  });

  it("leaves out pictures from other origins, over plain HTTP, or that are not URLs", () => {
    expect(providerPicture("https://lh3.example.org/a.png", issuer)).toBeUndefined();
    expect(providerPicture("http://auth.example.com/assets/v1/avatar", issuer)).toBeUndefined();
    expect(providerPicture("https://auth.example.com.evil.test/avatar", issuer)).toBeUndefined();
    expect(providerPicture("not a url", issuer)).toBeUndefined();
  });

  it("gives nothing without a picture or an issuer", () => {
    expect(providerPicture(null, issuer)).toBeUndefined();
    expect(providerPicture(undefined, issuer)).toBeUndefined();
    expect(providerPicture("https://auth.example.com/avatar", undefined)).toBeUndefined();
  });

  it("allows plain HTTP when the provider itself uses it, as on the local stack", () => {
    expect(providerPicture("http://localhost:8081/assets/v1/avatar", "http://localhost:8081")).toBe("http://localhost:8081/assets/v1/avatar");
  });
});
