import { DatePipe } from '@angular/common';
import { Component, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { combineLatest, EMPTY, expand, switchMap, tap, timer } from 'rxjs';
import { InvoiceApi } from '../invoice-api';
import { problem } from '../../../core/problem';
import { copy } from '../../../core/pt-PT';
import { CategoryApi } from '../../categories/category-api';
import { dateLabel, money } from '../format';
import { isPending, type Page } from '../invoice';

const refreshDelayMs = 3000;

@Component({
  imports: [RouterLink, DatePipe],
  templateUrl: './invoice-list.html'
})
export class InvoiceList {
  private readonly api = inject(InvoiceApi);
  private readonly categories = inject(CategoryApi);
  readonly t = copy;
  readonly error = signal('');
  readonly data = signal<Page | null>(null);
  readonly page = signal(0);
  readonly pending = signal(false);
  readonly isPending = isPending;
  readonly labels = new Map<string, string>();
  readonly money = money;
  readonly date = dateLabel;

  constructor() {
    const pages = inject(ActivatedRoute).queryParamMap.pipe(
      tap(params => {
        this.page.set(Math.max(0, Number(params.get('p')) || 0));
        this.pending.set(params.get('pending') === 'true');
        this.data.set(null);
      }),
      switchMap(() => this.watchPage(this.page(), this.pending()))
    );
    combineLatest([pages, this.categories.catalog()]).pipe(takeUntilDestroyed()).subscribe({
      next: ([page, catalog]) => {
        for (const item of catalog.categories) this.labels.set(item.code, item.label);
        this.data.set(page);
      },
      error: error => this.error.set(problem(error))
    });
  }

  private watchPage(page: number, pending: boolean) {
    const load = () => this.api.list(page, pending);
    return load().pipe(expand(result => {
      if (!result.items.some(item => isPending(item.status))) return EMPTY;
      return timer(refreshDelayMs).pipe(switchMap(load));
    }));
  }

  retry() { window.location.reload(); }
}
