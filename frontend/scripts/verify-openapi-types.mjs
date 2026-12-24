import { execFileSync } from "node:child_process";
import { existsSync, mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { createRequire } from "node:module";
import { tmpdir } from "node:os";
import { dirname, join, resolve } from "node:path";
import { fileURLToPath } from "node:url";

const require = createRequire(import.meta.url);
const scriptDir = dirname(fileURLToPath(import.meta.url));
const frontendDir = resolve(scriptDir, "..");
const specPath = resolve(frontendDir, "../api/src/main/resources/openapi/openapi.json");
const targetPath = resolve(frontendDir, "src/api/openapi-schema.d.ts");
const writeMode = process.argv.includes("--write");

function resolvePackageBin(packageName, binName) {
  const pkgJsonPath = require.resolve(`${packageName}/package.json`);
  const pkg = JSON.parse(readFileSync(pkgJsonPath, "utf8"));
  const binRelPath = typeof pkg.bin === "string" ? pkg.bin : pkg.bin?.[binName];
  if (!binRelPath) {
    throw new Error(`Unable to resolve '${binName}' binary from package '${packageName}'.`);
  }
  return resolve(dirname(pkgJsonPath), binRelPath);
}

const openapiCli = resolvePackageBin("openapi-typescript", "openapi-typescript");
const biomeCli = resolvePackageBin("@biomejs/biome", "biome");

const tempDir = mkdtempSync(join(tmpdir(), "tayt-openapi-types-"));
const tempOutput = join(tempDir, "openapi-schema.d.ts");

try {
  execFileSync(process.execPath, [openapiCli, specPath, "-o", tempOutput], {
    cwd: frontendDir,
    stdio: "inherit",
  });
  const rawGenerated = readFileSync(tempOutput, "utf8");
  const expected = execFileSync(
    process.execPath,
    [biomeCli, "format", "--stdin-file-path", "src/api/openapi-schema.d.ts"],
    {
      cwd: frontendDir,
      input: rawGenerated,
      encoding: "utf8",
      stdio: ["pipe", "pipe", "inherit"],
    },
  );

  if (writeMode) {
    mkdirSync(dirname(targetPath), { recursive: true });
    writeFileSync(targetPath, expected, "utf8");
    process.stdout.write(`Updated ${targetPath}\n`);
  } else if (!existsSync(targetPath)) {
    process.stderr.write(
      "OpenAPI TypeScript schema file is missing. Run `npm run openapi:generate` inside frontend/.\n",
    );
    process.exitCode = 1;
  } else {
    const actual = readFileSync(targetPath, "utf8");
    if (expected !== actual) {
      const expectedLines = expected.split("\n");
      const actualLines = actual.split("\n");
      const firstDiff = expectedLines.findIndex((line, index) => line !== actualLines[index]);
      const lineNum =
        firstDiff === -1 ? Math.min(expectedLines.length, actualLines.length) + 1 : firstDiff + 1;
      process.stderr.write(
        `OpenAPI TypeScript schema is out of sync with api/src/main/resources/openapi/openapi.json (first difference at line ${lineNum}). ` +
          "Run `npm run openapi:generate` inside frontend/.\n",
      );
      process.exitCode = 1;
    }
  }
} finally {
  rmSync(tempDir, { recursive: true, force: true });
}
