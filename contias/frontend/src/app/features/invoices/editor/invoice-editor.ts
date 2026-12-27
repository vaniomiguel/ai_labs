import { Component, DestroyRef, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { NonNullableFormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { catchError, EMPTY, forkJoin, of, switchMap, tap } from 'rxjs';
import { InvoiceApi } from '../invoice-api';
import { problem } from '../../../core/problem';
import { copy } from '../../../core/pt-PT';
import { CategoryApi, type Catalog, type Category } from '../../categories/category-api';
import { CategoryPicker } from '../../categories/category-picker';
import { taxIdPattern, totalPattern, type Details, type InvoiceAction, type Mode } from '../invoice';
import { validateFile } from '../attachment';
import { CategoryReview } from './category-review';
import { ExtractionPreview } from './extraction-preview';

const nonBlank = [Validators.required, Validators.pattern(/\S/u)];

@Component({
  providers: [ExtractionPreview, CategoryReview],
  imports: [ReactiveFormsModule, RouterLink, CategoryPicker],
  templateUrl: './invoice-editor.html'
})
export class InvoiceEditor {
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly api = inject(InvoiceApi);
  private readonly categories = inject(CategoryApi);
  private readonly destroy = inject(DestroyRef);
  readonly t = copy;
  readonly mode: Mode = this.route.snapshot.data['mode'];
  readonly form = inject(NonNullableFormBuilder).group({
    issuer: ['', nonBlank],
    taxId: ['', Validators.pattern(taxIdPattern)],
    number: '',
    issueDate: ['', Validators.required],
    total: ['', [Validators.required, Validators.pattern(totalPattern)]],
    description: ['', nonBlank],
    categories: [[] as string[], Validators.required],
    extractText: ''
  });
  readonly fields = this.form.controls;
  readonly ready = signal(false);
  readonly busy = signal(false);
  readonly review = inject(CategoryReview);
  readonly preview = inject(ExtractionPreview);
  readonly error = signal('');
  catalog: Category[] = [];
  accepted = false;
  id = 0;
  limit = 0;
  original = '';
  file: File | null = null;
  remove = false;
  fileError = '';

  constructor() {
    this.fields.extractText.valueChanges.pipe(takeUntilDestroyed()).subscribe(() => this.review.clear());
    this.route.paramMap.pipe(
      tap(params => {
        this.cancelPreview();
        this.id = Number(params.get('id'));
        this.ready.set(false);
        this.error.set('');
      }),
      switchMap(() => forkJoin({
        catalog: this.categories.catalog(),
        invoice: this.mode === 'edit' ? this.api.load(this.id) : of(null)
      }).pipe(catchError((error: unknown) => {
        this.error.set(problem(error));
        return EMPTY;
      }))),
      takeUntilDestroyed()
    ).subscribe(({ catalog, invoice }) => this.initialize(catalog, invoice));
  }

  private initialize(catalog: Catalog, invoice: Details | null) {
    this.accepted = invoice?.status === 'ACCEPTED';
    this.limit = catalog.maxFileBytes;
    this.catalog = catalog.categories;
    this.file = null;
    this.remove = false;
    this.fileError = '';
    this.original = invoice?.file?.filename ?? '';
    if (invoice) {
      this.form.reset({
        issuer: invoice.issuer ?? '', issueDate: invoice.issueDate ?? '',
        description: invoice.description ?? '', categories: invoice.categories,
        number: invoice.number ?? '', taxId: invoice.taxId ?? '',
        extractText: invoice.extractText ?? '', total: invoice.total?.replace('.', ',') ?? ''
      });
    }
    this.review.options.set(invoice?.suggestions ?? {});
    this.ready.set(true);
  }

  private cancelPreview() {
    this.preview.cancel();
    this.review.clear();
  }

  choose(input: HTMLInputElement) {
    const file = input.files?.item(0);
    if (!file) return;
    this.cancelPreview();
    this.fileError = validateFile(file, this.limit);
    this.file = this.fileError ? null : file;
    input.value = '';
    if (this.file) this.extract(false);
  }

  clearFile() {
    this.cancelPreview();
    if (this.fileError) {
      this.fileError = '';
      return;
    }
    this.remove = !this.file && !!this.original && !this.remove;
    this.file = null;
  }

  private get canSubmit() {
    return this.ready() && !this.fileError && !this.busy() && !this.preview.loading();
  }

  get canSave() {
    if (this.accepted) return this.canSubmit && this.form.valid;
    const { issuer, taxId, total } = this.fields;
    return this.canSubmit && issuer.valid && taxId.valid && !total.hasError('pattern');
  }

  get canAccept() {
    return !this.accepted && this.canSubmit && this.form.valid;
  }

  save(action: InvoiceAction) {
    if (action === 'ACCEPT' ? !this.canAccept : !this.canSave) return;
    this.review.cancel();
    this.busy.set(true);
    this.error.set('');
    const values = this.form.getRawValue();
    const entry = {
      ...values, action,
      issueDate: values.issueDate || null,
      total: values.total.replace(',', '.') || null
    };
    this.api.save(entry, this.file, this.mode, this.id, this.remove)
      .pipe(takeUntilDestroyed(this.destroy)).subscribe({
        next: result => void this.router.navigate(['/faturas', result?.id ?? this.id]),
        error: error => {
          this.error.set(problem(error));
          this.busy.set(false);
        }
      });
  }

  get canExtract() {
    return !!this.file || (!!this.original && !this.remove);
  }

  extract(classify = true) {
    if (!this.canExtract || this.preview.loading() || this.busy()) return;
    this.review.cancel();
    this.preview.start(this.file, this.id, text => this.applyText(text, classify));
  }

  private applyText(text: string, classify: boolean) {
    const control = this.fields.extractText;
    if (control.value.trim() && !window.confirm(this.t.replaceText)) return;
    control.setValue(text);
    control.markAsDirty();
    if (classify) this.review.classify(text, this.fields.categories);
  }
}
