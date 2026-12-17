import { authenticatedPost } from "../_shared/http.ts";
import { authenticate } from "../_shared/supabase.ts";
import { deleteCar } from "../_shared/delete-car.ts";

Deno.serve(authenticatedPost(authenticate, deleteCar));
