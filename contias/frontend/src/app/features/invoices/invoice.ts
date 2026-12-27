export const totalPattern = /^(?!0+(?:[.,]0+)?$)\d{1,17}(?:[.,]\d{1,2})?$/;
export const taxIdPattern = /^[\p{L}\p{N}]*$/u;

export type Status = 'WAITING' | 'PROCESSING' | 'TO_REVIEW' | 'ACCEPTED';

export function isPending(status: Status) {
  return status === 'WAITING' || status === 'PROCESSING';
}

export interface Summary {
  status: Status;
  processingError: 'OCR' | 'AI' | 'PROCESSING' | null;
  lastSavedAt: string | null;
  id: number;
  issuer: string | null;
  number: string | null;
  issueDate: string | null;
  total: string | null;
  categories: string[];
}
export interface Page { items: (Summary & { filename: string | null })[]; more: boolean }
export type Evidence = Record<string, string>;
export interface CategorySuggestions { matches: Evidence; alternatives: Evidence }
export interface Details extends Summary {
  suggestions: Evidence;
  taxId: string | null;
  description: string | null;
  extractText: string | null;
  file: { filename: string; mediaType: string; sizeBytes: number } | null;
}
export type InvoiceAction = 'SAVE' | 'ACCEPT';
export type Entry = { action: InvoiceAction } & Omit<Details, 'suggestions' | 'id' | 'file' | 'status' | 'processingError' | 'lastSavedAt'>;
export type Mode = 'manual' | 'edit';
