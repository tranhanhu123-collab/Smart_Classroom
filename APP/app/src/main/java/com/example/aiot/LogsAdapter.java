package com.example.aiot;

import android.view.LayoutInflater;
import android.view.ViewGroup;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;
import com.example.aiot.databinding.ItemLogBinding;
import java.util.*;

public class LogsAdapter extends RecyclerView.Adapter<LogsAdapter.VH> {

    private final List<LogItem> items = new ArrayList<>();

    public void setItems(List<LogItem> data) {
        items.clear();
        items.addAll(data);
        notifyDataSetChanged();
    }

    static class VH extends RecyclerView.ViewHolder {
        ItemLogBinding b;
        VH(ItemLogBinding b) { super(b.getRoot()); this.b = b; }
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ItemLogBinding b = ItemLogBinding.inflate(
                LayoutInflater.from(parent.getContext()), parent, false);
        return new VH(b);
    }

    @Override
    public void onBindViewHolder(@NonNull VH h, int position) {
        LogItem it = items.get(position);
        h.b.tvTs.setText(it.ts);
        h.b.tvMsg.setText(it.msg);
    }

    @Override
    public int getItemCount() { return items.size(); }
}
