begin;

-- The hosted gateway can read object metadata before delivering an authenticated download.
alter policy car_documents_download on storage.objects using (
    bucket_id = 'car-documents'
    and storage.allow_any_operation(array['object.get_authenticated', 'object.get_authenticated_info',
                                         'object.head_authenticated_info', 'object.info_authenticated'])
    and exists (select 1 from public.documents d join public.cars c on c.id=d.car_id
                where d.storage_path=storage.objects.name and c.user_id=(select auth.uid())
                  and d.storage_path like c.user_id::text || '/%'
                  and c.status='active' and d.status='ready')
);

commit;
