begin;
-- The hosted CDN can serve a previous authenticated download after deletion.
-- Downloads now check live document metadata in an uncached Edge Function.
drop policy car_documents_download on storage.objects;
commit;
