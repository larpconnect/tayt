import { afterEach, describe, expect, it, vi } from "vitest";
import { mountApp } from "./mount.tsx";

afterEach(() => {
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
  document.body.innerHTML = "";
});

describe("mountApp", () => {
  it("returns undefined when root element is null", () => {
    expect(mountApp(null)).toBeUndefined();
  });

  it("mounts App into a provided root element and returns a disposer", () => {
    vi.stubGlobal(
      "fetch",
      vi.fn(async () => new Response(JSON.stringify({ status: "UP" }), { status: 200 })),
    );
    const root = document.createElement("div");

    const dispose = mountApp(root);

    expect(typeof dispose).toBe("function");
    expect(root.querySelector("header")?.textContent).toContain("Skein");
    dispose?.();
    expect(root.innerHTML).toBe("");
  });

  it("mounts into #root when the index entrypoint executes", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn(async () => new Response(JSON.stringify({ status: "UP" }), { status: 200 })),
    );
    const root = document.createElement("div");
    root.id = "root";
    document.body.appendChild(root);

    await import("./index.tsx");

    expect(root.querySelector("header")?.textContent).toContain("Skein");
  });
});
