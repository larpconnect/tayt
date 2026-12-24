import { render } from "@solidjs/web";
import { App } from "./App.tsx";

export function mountApp(rootElement: HTMLElement | null): (() => void) | undefined {
  if (rootElement === null) {
    return undefined;
  }
  return render(() => <App />, rootElement);
}
