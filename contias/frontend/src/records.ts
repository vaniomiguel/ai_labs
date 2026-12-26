import { DatePipe } from '@angular/common';
import { Component, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { combineLatest, EMPTY, expand, forkJoin, switchMap, tap, timer } from 'rxjs';
import { Api, dateLabel, isPending, money, problem, type Page, type Details } from './api';
import { copy } from './pt-PT';

const refreshDelayMs = 3000;

@Component({
  imports: [RouterLink, DatePipe],
  templateUrl: './book.html'
})
export class Book {
  private readonly api = inject(Api);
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
    combineLatest([pages, this.api.catalog()]).pipe(takeUntilDestroyed()).subscribe({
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

@Component({
  imports: [RouterLink],
  templateUrl: './detail.html'
})
export class Detail {
  private readonly api = inject(Api);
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
      tap(() => this.record.set(null)),
      switchMap(params => forkJoin({ invoice: this.api.load(Number(params.get('id'))), catalog: this.api.catalog() })),
      takeUntilDestroyed()
    ).subscribe({
      next: ({ invoice, catalog }) => {
        for (const item of catalog.categories) this.labels.set(item.code, item.label);
        this.record.set(invoice);
      },
      error: error => this.error.set(problem(error))
    });
  }

  remove(invoice: Details) {
    this.busy.set(true);
    this.api.delete(invoice.id).subscribe({
      next: () => void this.router.navigate(['/']),
      error: error => {
        this.busy.set(false);
        this.error.set(problem(error));
      }
    });
  }
}
