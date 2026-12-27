import { DestroyRef, Injectable, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import type { FormControl } from '@angular/forms';
import { finalize, type Subscription } from 'rxjs';
import type { Evidence } from '../invoice';
import { InvoiceApi } from '../invoice-api';

@Injectable()
export class CategoryReview {
  private readonly api = inject(InvoiceApi);
  private readonly destroy = inject(DestroyRef);
  private request?: Subscription;
  readonly options = signal<Evidence>({});
  readonly loading = signal(false);
  readonly failed = signal(false);

  classify(text: string, selection: FormControl<string[]>) {
    this.clear();
    const initial = selection.value;
    this.loading.set(true);
    this.request = this.api.suggestCategories(text).pipe(
      takeUntilDestroyed(this.destroy),
      finalize(() => this.loading.set(false))
    ).subscribe({
      next: ({ matches, alternatives }) => {
        if (initial.length || selection.value !== initial) {
          this.options.set({ ...matches, ...alternatives });
          return;
        }
        selection.setValue(Object.keys(matches).sort());
        this.options.set(alternatives);
      },
      error: () => this.failed.set(true)
    });
  }

  cancel() {
    this.request?.unsubscribe();
    this.failed.set(false);
  }

  clear() {
    this.cancel();
    this.options.set({});
  }
}
