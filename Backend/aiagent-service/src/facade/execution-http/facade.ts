import { ExecutionRegistry } from '../../services/execution-http/registry';
export class ExecutionFacade {
  constructor(readonly registry: ExecutionRegistry) {}
  start(id: string, input: unknown) { return this.registry.start(id, input); }
  get(id: string, attempt: unknown) { return this.registry.get(id, attempt); }
  cancel(id: string, attempt: unknown) { return this.registry.cancel(id, attempt); }
}
