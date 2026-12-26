import { inject, Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';

export interface Category { code: string; label: string; parent: string | null }
export interface Catalog { categories: Category[]; maxFileBytes: number }

@Injectable({ providedIn: 'root' })
export class CategoryApi {
  private readonly http = inject(HttpClient);

  catalog(q = '') {
    return this.http.get<Catalog>('/api/categories', { params: q ? { q } : {} });
  }
}
