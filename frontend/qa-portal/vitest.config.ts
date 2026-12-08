import { defineConfig } from 'vitest/config';

// Un worker evita competencia de procesos sobre bind mounts Docker Desktop.
export default defineConfig({ test: { pool: 'threads', maxWorkers: 1 } });
