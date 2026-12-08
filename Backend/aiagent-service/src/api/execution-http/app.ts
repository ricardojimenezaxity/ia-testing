import express, { ErrorRequestHandler } from 'express';
import { ExecutionFacade } from '../../facade/execution-http/facade';
import { HttpError } from '../../services/execution-http/contracts';
export function createApp(facade: ExecutionFacade) {
  const app = express();
  app.disable('x-powered-by'); app.set('query parser', 'simple');
  app.use(express.json({ limit: '24kb', strict: true }));
  app.get('/internal/v1/health', (_req, res) => { res.json({ instanceId: facade.registry.instanceId, mode: 'MOCK',
    ...(facade.registry.contractVersion === 2 ? { contractVersion: 2, capabilities: ['cancellation-confirmation', 'dispatch-deadline'] } : {}) }); });
  const path = '/internal/v1/executions/:executionId';
  app.post(path, (req, res) => {
    const attempt = facade.start(req.params.executionId, req.body as unknown);
    res.status(attempt.created ? 202 : 200).json(attempt.view);
  });
  app.get(path, (req, res) => { res.json(facade.get(req.params.executionId, req.query.attemptId)); });
  app.post(path + '/cancel', (req, res) => {
    const view = facade.cancel(req.params.executionId, req.query.attemptId);
    res.status(view.status === 'CANCEL_REQUESTED' ? 202 : 200).json(view);
  });
  app.use((_req, res) => { res.status(404).json({ errorCode: 'NOT_FOUND' }); });
  const handler: ErrorRequestHandler = (error: unknown, _req, res, _next) => {
    if (error instanceof HttpError) res.status(error.status).json({ errorCode: error.code });
    else if (error instanceof SyntaxError) res.status(400).json({ errorCode: 'JSON_CONTRACT' });
    else if (typeof error === 'object' && error !== null && 'type' in error && error.type === 'entity.too.large') res.status(413).json({ errorCode: 'PAYLOAD_LIMIT' });
    else res.status(500).json({ errorCode: 'INTERNAL_ERROR' });
  };
  app.use(handler);
  return app;
}
