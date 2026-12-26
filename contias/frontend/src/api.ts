import { inject, Injectable } from '@angular/core';
import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { copy } from './pt-PT';

export interface Category { code: string; label: string; parent: string | null }
export interface Catalog { categories: Category[]; maxFileBytes: number }
export type Status = 'WAITING' | 'PROCESSING' | 'TO_REVIEW' | 'SAVED';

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
export interface Details extends Summary {
  taxId: string | null;
  description: string | null;
  extractText: string | null;
  file: { filename: string; mediaType: string; sizeBytes: number } | null;
}
export type Entry = Omit<Details, 'id' | 'file' | 'status' | 'processingError' | 'lastSavedAt'>;
export type Mode = 'manual' | 'upload' | 'edit';

const endpoint = '/api/invoices';
const euros = new Intl.NumberFormat('pt-PT', { style: 'currency', currency: 'EUR' });

export function money(value: string | null) {
  if (!value) return '—';
  const [whole, fraction] = value.split('.');
  return euros.formatToParts(BigInt(whole ?? '0')).map(part =>
    part.type === 'fraction' ? (fraction ?? '').padEnd(2, '0') : part.value
  ).join('');
}

export function dateLabel(iso: string | null) {
  if (!iso) return '—';
  return iso.split('-').reverse().join('/');
}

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

@Injectable({ providedIn: 'root' })
export class Api {
  private readonly http = inject(HttpClient);

  catalog(q = '') {
    return this.http.get<Catalog>('/api/categories', { params: q ? { q } : {} });
  }
  list(page: number, pending: boolean) {
    return this.http.get<Page>(endpoint, { params: { page, pending } });
  }
  load(id: number) { return this.http.get<Details>(endpoint + '/' + id); }
  retry(id: number) { return this.http.post<void>(endpoint + '/' + id + '/retry', null); }
  delete(id: number) { return this.http.delete<void>(endpoint + '/' + id); }

  extract(file: File | null, id: number) {
    const body = new FormData();
    if (file) body.append('file', file);
    const url = file ? endpoint + '/extract' : endpoint + '/' + id + '/extract';
    return this.http.post<{ text: string }>(url, file ? body : null, { timeout: 100_000 });
  }

  upload(file: File) {
    const body = new FormData();
    body.append('file', file);
    return this.http.post<{ id: number }>(endpoint + '/upload', body);
  }

  save(entry: Entry, file: File | null, mode: Mode, id: number, remove: boolean) {
    const fileAction = file ? 'REPLACE' : remove ? 'REMOVE' : 'KEEP';
    const payload = mode === 'edit' ? { ...entry, fileAction } : entry;
    const body = new FormData();
    body.append('invoice', new Blob([JSON.stringify(payload)], { type: 'application/json' }));
    if (file) body.append('file', file);
    if (mode === 'edit') return this.http.put<{ id: number } | null>(endpoint + '/' + id, body);
    return this.http.post<{ id: number } | null>(endpoint, body);
  }
}
