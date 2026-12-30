(ns tech.thomas-sojka.shopping-cards.ingredient-order
  (:require [clojure.edn :as edn]
            #?(:cljs [shadow.resource :as resource]
               :clj [clojure.java.io :as io])))

(def orders
  (edn/read-string
   #?(:cljs (resource/inline "ingredient-order.edn")
      :clj (slurp (io/resource "ingredient-order.edn")))))
