import { Component, computed, DestroyRef, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { catchError, EMPTY, finalize, forkJoin, skip, switchMap, takeUntil, tap } from 'rxjs';
import { InvoiceApi } from '../invoice-api';
import { problem } from '../../../core/problem';
import { copy } from '../../../core/pt-PT';
import { CategoryApi } from '../../categories/category-api';
import { dateLabel, money } from '../format';
import { taxIdPattern, totalPattern, type Details } from '../invoice';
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
  private readonly route = inject(ActivatedRoute);
  readonly record = signal<Details | null>(null);
  readonly canAccept = computed(() => {
    const invoice = this.record();
    return invoice?.status === 'TO_REVIEW' && !!invoice.issueDate && !!invoice.issuer?.trim()
      && !!invoice.description?.trim() && invoice.categories.length > 0
      && totalPattern.test(invoice.total ?? '') && taxIdPattern.test(invoice.taxId ?? '');
  });
  readonly labels = new Map<string, string>();
  readonly error = signal('');
  readonly busy = signal(false);
  readonly t = copy;
  readonly money = money;
  readonly date = dateLabel;

  constructor() {
    this.route.paramMap.pipe(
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

  accept(invoice: Details) {
    if (this.busy() || !this.canAccept()) return;
    this.busy.set(true);
    this.error.set('');
    this.api.accept(invoice.id).pipe(
      takeUntil(this.route.paramMap.pipe(skip(1))),
      takeUntilDestroyed(this.destroy),
      finalize(() => this.busy.set(false))
    ).subscribe({
      next: saved => this.record.set(saved),
      error: error => this.error.set(problem(error))
    });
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
