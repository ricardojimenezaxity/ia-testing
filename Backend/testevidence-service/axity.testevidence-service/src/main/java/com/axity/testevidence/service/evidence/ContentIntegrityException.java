package com.axity.testevidence.service.evidence;

import java.io.IOException;

/** Missing/corrupt content is distinct from permission, I/O and platform failures. */
final class ContentIntegrityException extends IOException {
  ContentIntegrityException() { super("CONTENT_INTEGRITY"); }
}
