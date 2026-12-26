// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Unsloth AI Inc. team. All rights reserved. See /studio/LICENSE.AGPL-3.0

import { TRAINING_ENABLED } from "@/config/features";
import { createRoute, lazyRouteComponent } from "@tanstack/react-router";
import { requireAuth } from "../auth-guards";
import { Route as rootRoute } from "./__root";

const DataRecipesPage = lazyRouteComponent(
  () => (TRAINING_ENABLED ? import("@/features/data-recipes") : Promise.reject(new Error("Training is off"))),
  "DataRecipesPage",
);

export const Route = createRoute({
  getParentRoute: () => rootRoute,
  path: "/data-recipes",
  staticData: { titleKey: "routes.dataRecipes" },
  beforeLoad: () => requireAuth(),
  component: DataRecipesPage,
});
