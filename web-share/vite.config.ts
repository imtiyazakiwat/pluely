import { defineConfig } from "vite";
import { fileURLToPath } from "node:url";

// Static share page for computers. Build with `npm run web-share:build` and
// host the web-share/dist folder on any HTTPS static host.
export default defineConfig({
  root: fileURLToPath(new URL(".", import.meta.url)),
  // Relative asset paths, so it works from a sub-path such as GitHub Pages.
  base: "./",
  build: {
    outDir: "dist",
    emptyOutDir: true,
  },
  server: { port: 4173, strictPort: true },
  preview: { port: 4173, strictPort: true },
});
