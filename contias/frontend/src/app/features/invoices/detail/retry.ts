import { Component, DestroyRef, inject, input, output, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { InvoiceApi } from '../invoice-api';
import { problem } from '../../../core/problem';
import { copy } from '../../../core/pt-PT';

@Component({
  selector: 'app-retry',
  template: `
    <button type="button" [disabled]="busy()" (click)="retry()">{{ t.retry }}</button>
    @if (error()) { <span role="alert">{{ error() }}</span> }
  `
})
export class Retry {
  private readonly destroy = inject(DestroyRef);
  private readonly api = inject(InvoiceApi);
  readonly id = input.required<number>();
  readonly queued = output<void>();
  readonly busy = signal(false);
  readonly error = signal('');
  readonly t = copy;

  retry() {
    if (this.busy()) return;
    this.busy.set(true);
    this.error.set('');
    this.api.retry(this.id()).pipe(takeUntilDestroyed(this.destroy)).subscribe({
      next: () => this.queued.emit(),
      error: error => {
        this.busy.set(false);
        this.error.set(problem(error));
      }
    });
  }
}
