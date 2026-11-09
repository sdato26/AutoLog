import { vinHandler } from "../_shared/vin-handler.ts";
import { vinServices } from "../_shared/vin-services.ts";

Deno.serve(vinHandler("create", vinServices()));
