import { DestroyRef, Injectable, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { finalize, type Subscription } from 'rxjs';
import { InvoiceApi } from '../invoice-api';

@Injectable()
export class ExtractionPreview {
  private readonly api = inject(InvoiceApi);
  private readonly destroy = inject(DestroyRef);
  private request?: Subscription;
  readonly loading = signal(false);
  readonly warning = signal(false);

  start(file: File | null, id: number, apply: (text: string) => void) {
    this.cancel();
    this.loading.set(true);
    this.request = this.api.extract(file, id).pipe(
      takeUntilDestroyed(this.destroy),
      finalize(() => this.loading.set(false))
    ).subscribe({
      next: ({ text }) => {
        if (text?.trim()) apply(text);
        else this.warning.set(true);
      },
      error: () => this.warning.set(true)
    });
  }

  cancel() {
    this.request?.unsubscribe();
    this.warning.set(false);
  }
}
