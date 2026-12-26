import { Component, DestroyRef, ElementRef, inject, signal, ViewChild } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Router, RouterLink } from '@angular/router';
import { copy } from '../../../core/pt-PT';
import { problem } from '../../../core/problem';
import { CategoryApi } from '../../categories/category-api';
import { validateFile } from '../attachment';
import { InvoiceApi } from '../invoice-api';

@Component({
  imports: [RouterLink],
  templateUrl: './invoice-upload.html'
})
export class InvoiceUpload {
  private readonly router = inject(Router);
  private readonly api = inject(InvoiceApi);
  private readonly destroy = inject(DestroyRef);
  readonly t = copy;
  readonly ready = signal(false);
  readonly busy = signal(false);
  readonly uploaded = signal(false);
  readonly error = signal('');
  limit = 0;
  fileError = '';

  constructor() {
    inject(CategoryApi).catalog().pipe(takeUntilDestroyed()).subscribe({
      next: catalog => {
        this.limit = catalog.maxFileBytes;
        this.ready.set(true);
      },
      error: error => this.error.set(problem(error))
    });
  }

  @ViewChild('uploadDialog')
  set uploadDialog(dialog: ElementRef<HTMLDialogElement> | undefined) {
    dialog?.nativeElement.showModal();
  }

  cancelUpload() {
    void this.router.navigate(['/'], { replaceUrl: true });
  }

  choose(input: HTMLInputElement) {
    const file = input.files?.item(0);
    if (!file || this.busy()) return;
    input.value = '';
    this.fileError = validateFile(file, this.limit);
    if (!this.fileError) this.enqueue(file);
  }

  private enqueue(file: File) {
    this.busy.set(true);
    this.error.set('');
    this.api.upload(file).pipe(takeUntilDestroyed(this.destroy)).subscribe({
      next: () => this.uploaded.set(true),
      error: error => {
        this.error.set(problem(error));
        this.busy.set(false);
      }
    });
  }
}
