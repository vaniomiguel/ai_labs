import { HttpErrorResponse } from '@angular/common/http';
import { copy } from './pt-PT';

export function problem(error: unknown) {
  if (!(error instanceof HttpErrorResponse)) return copy.failed;
  switch (error.status) {
    case 409: return copy.pendingMessage;
    case 404: return copy.missing;
    case 413: return copy.size;
    case 415: return copy.badFile;
    case 400: {
      const field: unknown = error.error?.field;
      return Object.entries(copy.errors).find(([name]) => name === field)?.[1] ?? copy.invalid;
    }
    default: return copy.failed;
  }
}
