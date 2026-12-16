import { authenticatedPost } from "../_shared/http.ts";
import { authenticate } from "../_shared/supabase.ts";
import { carPhoto } from "../_shared/car-photo.ts";

Deno.serve(authenticatedPost(authenticate, carPhoto));
