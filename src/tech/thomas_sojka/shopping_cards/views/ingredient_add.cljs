(ns tech.thomas-sojka.shopping-cards.views.ingredient-add
  (:require [re-frame.core :refer [dispatch subscribe]]
            [reagent.core :as r]
            [tech.thomas-sojka.shopping-cards.components :as c]
            [tech.thomas-sojka.shopping-cards.specs :as specs]))

(defn main [match]
  (let [{:keys [path]} (:parameters match)
        ingredient-name (r/atom (:ingredient-name path))
        ingredient-category (r/atom :ingredient-category/gewürze)
        pantry? (r/atom nil)
        location (r/atom nil)
        shop (r/atom specs/default-shop)]
    (fn []
      (let [kitchen-options @(subscribe [:orders/options "kitchen"])
            selected-location (or @location (ffirst kitchen-options))
            check? (specs/check-pantry? {:ingredient/category @ingredient-category
                                         :ingredient/check-pantry? @pantry?})]
        [:div.ph5-ns.flex.flex-column.h-100.pa4
         [:div
          [c/input-box
           [c/label {:for "ingredient-name"} "Name"]
           [c/input {:value @ingredient-name
                     :name "ingredient-name"
                     :on-change #(reset! ingredient-name ^js (.-target.value %))}]]
          [c/input-box
           [c/label {:for "ingredient-category"} "Kategorie"]
           [c/select
            {:value (name @ingredient-category)
             :name "ingredient-category"
             :on-change #(reset! ingredient-category (keyword (str "ingredient-category/" ^js  (.-target.value %))))}
            (for [[category label] @(subscribe [:orders/options "penny"])]
              ^{:key category} [:option {:value (name category)} label])]]
          [c/input-box
           [c/label {:for "ingredient-shop"} "Laden"]
           [c/select {:value @shop :name "ingredient-shop"
                      :on-change #(reset! shop (.. % -target -value))}
            (for [[key label] specs/shops]
              ^{:key key} [:option {:value key} label])]]
          [c/input-box
           [c/label {:for "kitchen-location"} "Küche"]
           [c/select {:value (or selected-location "") :name "kitchen-location"
                      :on-change #(reset! location (.. % -target -value))}
            (for [[key label] kitchen-options]
              ^{:key key} [:option {:value key} label])]]
          [:label.db.mv3
           [:input {:type "checkbox" :checked check?
                    :on-change #(reset! pantry? (.. % -target -checked))}]
           " Vorräte prüfen"]
          (if-let [problem @(subscribe [:ingredients/add-problem @ingredient-name])]
            [:p {:role "status"} problem]
            [c/button
             {:type "button"
              :on-click #(dispatch [:ingredients/add
                                    (cond-> {:ingredient/name @ingredient-name
                                             :ingredient/category @ingredient-category
                                             :ingredient/check-pantry? check?}
                                      (seq selected-location) (assoc :ingredient/kitchen-location selected-location)
                                      (not= @shop specs/default-shop) (assoc :ingredient/shop @shop))])}
             "Hinzufügen"])]]))))
