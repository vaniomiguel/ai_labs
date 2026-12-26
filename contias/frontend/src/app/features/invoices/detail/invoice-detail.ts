import { Component, DestroyRef, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { catchError, EMPTY, forkJoin, switchMap, tap } from 'rxjs';
import { InvoiceApi } from '../invoice-api';
import { problem } from '../../../core/problem';
import { copy } from '../../../core/pt-PT';
import { CategoryApi } from '../../categories/category-api';
import { dateLabel, money } from '../format';
import type { Details } from '../invoice';
import { Retry } from './retry';

@Component({
  imports: [RouterLink, Retry],
  templateUrl: './invoice-detail.html'
})
export class InvoiceDetail {
  private readonly destroy = inject(DestroyRef);
  private readonly api = inject(InvoiceApi);
  private readonly categories = inject(CategoryApi);
  private readonly router = inject(Router);
  readonly record = signal<Details | null>(null);
  readonly labels = new Map<string, string>();
  readonly error = signal('');
  readonly busy = signal(false);
  readonly t = copy;
  readonly money = money;
  readonly date = dateLabel;

  constructor() {
    inject(ActivatedRoute).paramMap.pipe(
      tap(() => {
        this.record.set(null);
        this.error.set('');
      }),
      switchMap(params => forkJoin({
        invoice: this.api.load(Number(params.get('id'))),
        catalog: this.categories.catalog()
      }).pipe(catchError((error: unknown) => {
        this.error.set(problem(error));
        return EMPTY;
      }))),
      takeUntilDestroyed()
    ).subscribe(({ invoice, catalog }) => {
      for (const item of catalog.categories) this.labels.set(item.code, item.label);
      this.record.set(invoice);
    });
  }

  showQueue() {
    void this.router.navigate(['/'], { queryParams: { pending: true } });
  }

  remove(invoice: Details) {
    this.busy.set(true);
    this.api.delete(invoice.id).pipe(takeUntilDestroyed(this.destroy)).subscribe({
      next: () => void this.router.navigate(['/']),
      error: error => {
        this.busy.set(false);
        this.error.set(problem(error));
      }
    });
  }
}
