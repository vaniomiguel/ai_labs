alter table invoice add column processing_error text
    check (processing_error in ('OCR', 'AI', 'PROCESSING'));
