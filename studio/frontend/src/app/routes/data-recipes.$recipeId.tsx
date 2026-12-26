// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Unsloth AI Inc. team. All rights reserved. See /studio/LICENSE.AGPL-3.0

import { TRAINING_ENABLED } from "@/config/features";
import { createRoute } from "@tanstack/react-router";
import type { ReactElement } from "react";
import { lazy } from "react";
import { requireAuth } from "../auth-guards";
import { Route as rootRoute } from "./__root";

const EditRecipePage = lazy(() =>
  TRAINING_ENABLED
    ? import("@/features/data-recipes").then((m) => ({
        default: m.EditRecipePage,
      }))
    : Promise.reject(new Error("Training is off")),
);

export const Route = createRoute({
  getParentRoute: () => rootRoute,
  path: "/data-recipes/$recipeId",
  staticData: { titleKey: "routes.dataRecipes" },
  beforeLoad: () => requireAuth(),
  component: DataRecipeEditorRoute,
});

function DataRecipeEditorRoute(): ReactElement {
  const { recipeId } = Route.useParams();
  // Keyed: a save still pending for the previous recipe must not lend its version to this one.
  return <EditRecipePage key={recipeId} recipeId={recipeId} />;
}
