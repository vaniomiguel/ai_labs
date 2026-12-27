import { inject, Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import type { CategorySuggestions, Details, Entry, Mode, Page } from './invoice';

const endpoint = '/api/invoices';
const extractionTimeoutMs = 100_000;

@Injectable({ providedIn: 'root' })
export class InvoiceApi {
  private readonly http = inject(HttpClient);

  list(page: number, pending: boolean) {
    return this.http.get<Page>(endpoint, { params: { page, pending } });
  }

  load(id: number) { return this.http.get<Details>(endpoint + '/' + id); }
  accept(id: number) { return this.http.post<Details>(endpoint + '/' + id + '/accept', null); }
  retry(id: number) { return this.http.post<void>(endpoint + '/' + id + '/retry', null); }
  delete(id: number) { return this.http.delete<void>(endpoint + '/' + id); }

  extract(file: File | null, id: number) {
    const body = new FormData();
    if (file) body.append('file', file);
    const url = file ? endpoint + '/extract' : endpoint + '/' + id + '/extract';
    return this.http.post<{ text: string }>(url, file ? body : null, { timeout: extractionTimeoutMs });
  }

  suggestCategories(text: string) {
    return this.http.post<CategorySuggestions>(endpoint + '/category-suggestions', { text }, { timeout: 300_000 });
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
