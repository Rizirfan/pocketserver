import { defineConfig } from "vite";
import react from "@vitejs/plugin-react";
import { resolve, dirname } from "node:path";
import { fileURLToPath } from "node:url";
import { existsSync } from "node:fs";

const __dirname = dirname(fileURLToPath(import.meta.url));
// msg.html is optional (Quick Msg page, copied into Android assets after build);
// only include it when present so the main/landing/desktop builds don't fail without it.
const inputs: Record<string, string> = {
  main: resolve(__dirname, "index.html"),
  landing: resolve(__dirname, "landing.html"),
};
if (existsSync(resolve(__dirname, "msg.html"))) inputs.msg = resolve(__dirname, "msg.html");

export default defineConfig({
  plugins: [react()],
  server: {
    port: 5173,
  },
  build: {
    rollupOptions: {
      input: inputs,
    },
  },
});
