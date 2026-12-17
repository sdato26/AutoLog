import { authenticatedPost } from "../_shared/http.ts";
import { authenticate } from "../_shared/supabase.ts";
import { documentHandler } from "../_shared/documents.ts";

Deno.serve(authenticatedPost(authenticate, documentHandler("complete")));
